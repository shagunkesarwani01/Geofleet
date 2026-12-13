package com.example.geofleet;

import com.example.geofleet.enums.OrderStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderStatusTest {

    @Test
    void shouldAllowValidOrderLifecycleTransitions() {
        assertTrue(OrderStatus.PLACED.canTransitionTo(OrderStatus.ACCEPTED));
        assertTrue(OrderStatus.ACCEPTED.canTransitionTo(OrderStatus.PREPARING));
        assertTrue(OrderStatus.PREPARING.canTransitionTo(OrderStatus.READY_FOR_PICKUP));
        assertTrue(OrderStatus.READY_FOR_PICKUP.canTransitionTo(OrderStatus.RIDER_ASSIGNED));
        assertTrue(OrderStatus.RIDER_ASSIGNED.canTransitionTo(OrderStatus.PICKED_UP));
        assertTrue(OrderStatus.PICKED_UP.canTransitionTo(OrderStatus.DELIVERED));
    }

    @Test
    void shouldRejectSkippingStates() {
        assertFalse(OrderStatus.PLACED.canTransitionTo(OrderStatus.DELIVERED));
        assertFalse(OrderStatus.ACCEPTED.canTransitionTo(OrderStatus.PICKED_UP));
        assertFalse(OrderStatus.DELIVERED.canTransitionTo(OrderStatus.CANCELLED));
    }

    @Test
    void shouldAllowCancellationOnlyWhenPlaced() {
        assertTrue(OrderStatus.PLACED.isCancellable());
        assertFalse(OrderStatus.ACCEPTED.isCancellable());
        assertFalse(OrderStatus.PREPARING.isCancellable());
        assertFalse(OrderStatus.PICKED_UP.isCancellable());
    }
}