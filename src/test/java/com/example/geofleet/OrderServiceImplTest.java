package com.example.geofleet;

import com.example.geofleet.dtos.OrderCreateRequestDto;
import com.example.geofleet.entities.*;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.exception.OrderStateException;
import com.example.geofleet.repository.*;
import com.example.geofleet.service.SlidingWindowRateLimiter;
import com.example.geofleet.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock private OrderRepository orderRepository;
    @Mock private UserRepository userRepository;
    @Mock private RestaurantRepository restaurantRepository;
    @Mock private MenuItemRepository menuItemRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private SlidingWindowRateLimiter rateLimiter;

    @InjectMocks
    private OrderServiceImpl orderService;

    @Test
    void shouldReturnExistingOrderWithoutConsumingRateLimitOnDuplicateRetry() {
        OrderEntity existing = OrderEntity.builder()
                .id(101L)
                .idempotencyKey("idem-key-1")
                .status(OrderStatus.PLACED)
                .build();

        OrderCreateRequestDto request = new OrderCreateRequestDto();
        request.setIdempotencyKey("idem-key-1");

        when(orderRepository.findByIdempotencyKey("idem-key-1")).thenReturn(Optional.of(existing));

        OrderEntity result = orderService.placeOrder(request, 1L);

        assertEquals(101L, result.getId());
        verifyNoInteractions(rateLimiter);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void shouldCalculateTotalAndSaveNewOrder() {
        UserEntity customer = UserEntity.builder().id(1L).email("cust@geofleet.com").build();
        RestaurantEntity restaurant = RestaurantEntity.builder().id(10L).isOpen(true).build();
        MenuItemEntity paneer = MenuItemEntity.builder()
                .id(50L).restaurant(restaurant).name("Paneer Tikka")
                .price(new BigDecimal("240.00")).available(true).build();

        OrderCreateRequestDto request = new OrderCreateRequestDto();
        request.setRestaurantId(10L);
        request.setDeliveryAddress("Civil Lines, Prayagraj");
        request.setDeliveryLat(25.44);
        request.setDeliveryLng(81.84);
        request.setIdempotencyKey("new-key-99");
        request.setQuantities(Map.of(50L, 2));

        when(orderRepository.findByIdempotencyKey("new-key-99")).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(customer));
        when(restaurantRepository.findById(10L)).thenReturn(Optional.of(restaurant));
        when(menuItemRepository.findById(50L)).thenReturn(Optional.of(paneer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> {
            OrderEntity o = inv.getArgument(0);
            o.setId(202L);
            return o;
        });

        OrderEntity saved = orderService.placeOrder(request, 1L);

        assertEquals(new BigDecimal("480.00"), saved.getTotalAmount());
        assertEquals(OrderStatus.PLACED, saved.getStatus());
        verify(rateLimiter).validateOrThrow("order:customer:1", 5, Duration.ofMinutes(1));
    }

    @Test
    void shouldRejectCancellationOnceKitchenAcceptsOrder() {
        UserEntity customer = UserEntity.builder().id(1L).email("cust@geofleet.com").build();
        OrderEntity acceptedOrder = OrderEntity.builder()
                .id(303L)
                .customer(customer)
                .status(OrderStatus.ACCEPTED)
                .build();

        when(orderRepository.findByIdWithLock(303L)).thenReturn(Optional.of(acceptedOrder));

        assertThrows(OrderStateException.class, () -> orderService.cancelOrder(303L, 1L));
    }

    @Test
    void shouldBlockIdorCancellationByAnotherCustomer() {
        UserEntity owner = UserEntity.builder().id(1L).build();
        OrderEntity order = OrderEntity.builder().id(304L).customer(owner).status(OrderStatus.PLACED).build();

        when(orderRepository.findByIdWithLock(304L)).thenReturn(Optional.of(order));

        assertThrows(AccessDeniedException.class, () -> orderService.cancelOrder(304L, 999L));
    }
}