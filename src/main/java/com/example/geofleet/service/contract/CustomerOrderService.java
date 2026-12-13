package com.example.geofleet.service.contract;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.dtos.OrderCreateRequestDto;

import java.util.List;

public interface CustomerOrderService {

    OrderEntity placeOrder(OrderCreateRequestDto request, Long customerId);

    void cancelOrder(Long orderId, Long customerId);

    OrderEntity getCustomerOrderDetails(Long orderId, Long customerId);

    List<OrderEntity> getCustomerOrders(Long customerId);
}