package com.example.geofleet.service.contract;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.enums.OrderStatus;

import java.util.List;

public interface DeliveryService {

    List<OrderEntity> getActiveRiderDeliveries(Long riderUserId);

    OrderEntity updateDeliveryStatus(Long orderId, OrderStatus nextStatus, Long riderUserId);
}
