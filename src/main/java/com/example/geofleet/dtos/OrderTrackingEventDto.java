package com.example.geofleet.dtos;

import com.example.geofleet.enums.OrderStatus;
import java.time.Instant;

public record OrderTrackingEventDto(
        Long orderId,
        OrderStatus status,
        String message,
        Long riderId,
        String riderName,
        String riderVehicle,
        Double riderLat,
        Double riderLng,
        Instant timestamp
) {
    public static OrderTrackingEventDto statusUpdate(Long orderId, OrderStatus status, String message) {
        return new OrderTrackingEventDto(orderId, status, message, null, null, null, null, null, Instant.now());
    }
}
