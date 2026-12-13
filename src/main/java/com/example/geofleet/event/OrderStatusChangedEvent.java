package com.example.geofleet.event;

import com.example.geofleet.dtos.OrderTrackingEventDto;

public record OrderStatusChangedEvent(OrderTrackingEventDto payload) {}