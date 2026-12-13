package com.example.geofleet.service.impl;

import com.example.geofleet.dtos.OrderTrackingEventDto;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.OrderStatusHistoryEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.event.OrderStatusChangedEvent;
import com.example.geofleet.exception.OrderStateException;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.OrderStatusHistoryRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.service.contract.DeliveryService;
import com.example.geofleet.service.contract.RiderLocationService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DeliveryServiceImpl implements DeliveryService {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final RiderLocationService riderLocationService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(readOnly = true)
    public List<OrderEntity> getActiveRiderDeliveries(Long riderUserId) {
        RiderEntity rider = riderRepository.findByUserId(riderUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Rider profile not found."));

        return orderRepository.findByRiderIdAndStatusInOrderByCreatedAtDesc(
                rider.getId(),
                List.of(OrderStatus.RIDER_ASSIGNED, OrderStatus.PICKED_UP)
        );
    }

    @Override
    @Transactional
    public OrderEntity updateDeliveryStatus(Long orderId, OrderStatus nextStatus, Long riderUserId) {
        OrderEntity order = orderRepository.findByIdWithLock(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found."));

        if (order.getRider() == null || !order.getRider().getUser().getId().equals(riderUserId)) {
            throw new AccessDeniedException("You are not assigned to this delivery.");
        }

        if (!order.getStatus().canTransitionTo(nextStatus)
                || (nextStatus != OrderStatus.PICKED_UP && nextStatus != OrderStatus.DELIVERED)) {
            throw new OrderStateException("Invalid delivery transition from " + order.getStatus() + " to " + nextStatus);
        }

        OrderStatus oldStatus = order.getStatus();
        RiderEntity rider = order.getRider();
        order.setStatus(nextStatus);

        if (nextStatus == OrderStatus.DELIVERED) {
            order.setDeliveredAt(LocalDateTime.now());
            rider.setStatus(RiderStatus.ONLINE);
            riderRepository.save(rider);

            // Re-index rider in Redis Geo ONLY after MySQL transaction commits
            if (rider.getLastLat() != null && rider.getLastLng() != null) {
                Long riderId = rider.getId();
                double lat = rider.getLastLat();
                double lng = rider.getLastLng();
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        riderLocationService.syncRiderToGeoIndex(riderId, lat, lng);
                    }
                });
            }
        }

        OrderEntity savedOrder = orderRepository.save(order);

        historyRepository.save(OrderStatusHistoryEntity.builder()
                .order(savedOrder)
                .oldStatus(oldStatus)
                .newStatus(nextStatus)
                .changedBy(rider.getUser().getEmail())
                .build());

        String statusMsg = nextStatus == OrderStatus.PICKED_UP
                ? "Rider picked up your order and is on the way!"
                : "Order delivered successfully!";

        eventPublisher.publishEvent(new OrderStatusChangedEvent(new OrderTrackingEventDto(
                savedOrder.getId(),
                nextStatus,
                statusMsg,
                rider.getId(),
                rider.getUser().getName(),
                rider.getVehicleNumber(),
                rider.getLastLat(),
                rider.getLastLng(),
                Instant.now()
        )));

        return savedOrder;
    }
}