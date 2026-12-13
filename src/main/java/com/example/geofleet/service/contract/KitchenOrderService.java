package com.example.geofleet.service.contract;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.enums.OrderStatus;

import java.util.List;

public interface KitchenOrderService {

    List<OrderEntity> getActiveRestaurantOrders(Long ownerUserId);

    OrderEntity advanceOrderStatus(Long orderId, OrderStatus nextStatus, Long ownerUserId);
}