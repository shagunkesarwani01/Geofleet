package com.example.geofleet.service.impl;

import com.example.geofleet.dtos.OrderCreateRequestDto;
import com.example.geofleet.dtos.OrderTrackingEventDto;
import com.example.geofleet.entities.*;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.event.OrderReadyForDispatchEvent;
import com.example.geofleet.event.OrderStatusChangedEvent;
import com.example.geofleet.exception.OrderStateException;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.*;
import com.example.geofleet.service.SlidingWindowRateLimiter;
import com.example.geofleet.service.contract.CustomerOrderService;
import com.example.geofleet.service.contract.KitchenOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements CustomerOrderService, KitchenOrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final SlidingWindowRateLimiter rateLimiter;

    @Override
    @Transactional
    public OrderEntity placeOrder(OrderCreateRequestDto request, Long customerId) {
        Optional<OrderEntity> existingOrder = orderRepository.findByIdempotencyKey(request.getIdempotencyKey());
        if (existingOrder.isPresent()) {
            return existingOrder.get();
        }

        // Prevents order spamming - max 5 orders per customer in 1 minute
        rateLimiter.validateOrThrow("order:customer:" + customerId, 5, Duration.ofMinutes(1));

        UserEntity customer = userRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));

        RestaurantEntity restaurant = restaurantRepository.findById(request.getRestaurantId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found."));

        if (!restaurant.isOpen()) {
            throw new OrderStateException("This restaurant is currently closed.");
        }

        OrderEntity order = OrderEntity.builder()
                .customer(customer)
                .restaurant(restaurant)
                .status(OrderStatus.PLACED)
                .deliveryAddress(request.getDeliveryAddress().trim())
                .deliveryLat(request.getDeliveryLat())
                .deliveryLng(request.getDeliveryLng())
                .idempotencyKey(request.getIdempotencyKey().trim())
                .totalAmount(BigDecimal.ZERO)
                .build();

        BigDecimal totalAmount = BigDecimal.ZERO;

        for (Map.Entry<Long, Integer> entry : request.getQuantities().entrySet()) {
            Integer qty = entry.getValue();
            if (qty == null || qty <= 0) {
                continue;
            }

            MenuItemEntity menuItem = menuItemRepository.findById(entry.getKey())
                    .orElseThrow(() -> new ResourceNotFoundException("Menu item not found: " + entry.getKey()));

            if (!menuItem.getRestaurant().getId().equals(restaurant.getId())) {
                throw new IllegalArgumentException("Menu item does not belong to the selected restaurant.");
            }
            if (!menuItem.isAvailable()) {
                throw new OrderStateException("Menu item is currently unavailable: " + menuItem.getName());
            }

            BigDecimal lineTotal = menuItem.getPrice().multiply(BigDecimal.valueOf(qty));
            totalAmount = totalAmount.add(lineTotal);

            order.addItem(OrderItemEntity.builder()
                    .menuItem(menuItem)
                    .quantity(qty)
                    .priceAtOrder(menuItem.getPrice())
                    .build());
        }

        if (order.getItems().isEmpty()) {
            throw new IllegalArgumentException("Please select at least one item with quantity greater than 0.");
        }

        order.setTotalAmount(totalAmount);
        OrderEntity savedOrder = orderRepository.save(order);

        recordHistory(savedOrder, null, OrderStatus.PLACED, customer.getEmail());

        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                OrderTrackingEventDto.statusUpdate(savedOrder.getId(), OrderStatus.PLACED, "Order placed and awaiting restaurant confirmation.")
        ));

        return savedOrder;
    }

    @Override
    @Transactional
    public void cancelOrder(Long orderId, Long customerId) {
        OrderEntity order = orderRepository.findByIdWithLock(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found."));

        // Service-layer ownership check (IDOR protection)
        if (!order.getCustomer().getId().equals(customerId)) {
            throw new AccessDeniedException("You do not have permission to cancel this order.");
        }

        if (!order.getStatus().isCancellable()) {
            throw new OrderStateException("Order can no longer be cancelled once preparation has started (current status: " + order.getStatus() + ").");
        }

        OrderStatus oldStatus = order.getStatus();
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);

        recordHistory(order, oldStatus, OrderStatus.CANCELLED, order.getCustomer().getEmail());

        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                OrderTrackingEventDto.statusUpdate(order.getId(), OrderStatus.CANCELLED, "Order cancelled by customer.")
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public OrderEntity getCustomerOrderDetails(Long orderId, Long customerId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found."));

        if (!order.getCustomer().getId().equals(customerId)) {
            throw new AccessDeniedException("Unauthorized access to order.");
        }
        return order;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderEntity> getCustomerOrders(Long customerId) {
        return orderRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderEntity> getActiveRestaurantOrders(Long ownerUserId) {
        RestaurantEntity restaurant = restaurantRepository.findByOwnerId(ownerUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant profile not found."));

        return orderRepository.findByRestaurantIdAndStatusInOrderByCreatedAtAsc(
                restaurant.getId(),
                List.of(
                        OrderStatus.PLACED,
                        OrderStatus.ACCEPTED,
                        OrderStatus.PREPARING,
                        OrderStatus.READY_FOR_PICKUP,
                        OrderStatus.RIDER_ASSIGNED,
                        OrderStatus.PICKED_UP
                )
        );
    }

    @Override
    @Transactional
    public OrderEntity advanceOrderStatus(Long orderId, OrderStatus nextStatus, Long ownerUserId) {
        OrderEntity order = orderRepository.findByIdWithLock(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found."));

        if (!order.getRestaurant().getOwner().getId().equals(ownerUserId)) {
            throw new AccessDeniedException("You are not authorized to manage orders for this restaurant.");
        }

        if (!order.getStatus().canTransitionTo(nextStatus)
                || (nextStatus != OrderStatus.ACCEPTED && nextStatus != OrderStatus.PREPARING && nextStatus != OrderStatus.READY_FOR_PICKUP)) {
            throw new OrderStateException("Invalid kitchen status transition from " + order.getStatus() + " to " + nextStatus);
        }

        OrderStatus oldStatus = order.getStatus();
        order.setStatus(nextStatus);
        OrderEntity updatedOrder = orderRepository.save(order);

        recordHistory(updatedOrder, oldStatus, nextStatus, order.getRestaurant().getOwner().getEmail());

        eventPublisher.publishEvent(new OrderStatusChangedEvent(
                OrderTrackingEventDto.statusUpdate(updatedOrder.getId(), nextStatus, "Kitchen updated status to " + nextStatus)
        ));

        if (nextStatus == OrderStatus.READY_FOR_PICKUP) {
            eventPublisher.publishEvent(new OrderReadyForDispatchEvent(updatedOrder.getId()));
        }

        return updatedOrder;
    }

    private void recordHistory(OrderEntity order, OrderStatus oldStatus, OrderStatus newStatus, String changedBy) {
        historyRepository.save(OrderStatusHistoryEntity.builder()
                .order(order)
                .oldStatus(oldStatus)
                .newStatus(newStatus)
                .changedBy(changedBy)
                .build());
    }
}