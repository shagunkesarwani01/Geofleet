package com.example.geofleet.enums;

import java.util.EnumSet;
import java.util.Set;

public enum OrderStatus {
    PLACED,
    ACCEPTED,
    PREPARING,
    READY_FOR_PICKUP,
    RIDER_ASSIGNED,
    PICKED_UP,
    DELIVERED,
    CANCELLED;

    public Set<OrderStatus> allowedNextStates() {
        return switch (this) {
            case PLACED -> EnumSet.of(ACCEPTED, CANCELLED);
            case ACCEPTED -> EnumSet.of(PREPARING);
            case PREPARING -> EnumSet.of(READY_FOR_PICKUP);
            case READY_FOR_PICKUP -> EnumSet.of(RIDER_ASSIGNED);
            case RIDER_ASSIGNED -> EnumSet.of(PICKED_UP);
            case PICKED_UP -> EnumSet.of(DELIVERED);
            case DELIVERED, CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }

    public boolean canTransitionTo(OrderStatus nextState) {
        return nextState != null && allowedNextStates().contains(nextState);
    }

    public boolean isCancellable() {
        return this == PLACED;
    }

    public boolean isTerminal() {
        return this == DELIVERED || this == CANCELLED;
    }
}