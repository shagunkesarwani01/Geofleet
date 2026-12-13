package com.example.geofleet.scheduler;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.service.contract.DispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class DispatchRetryScheduler {

    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;

    @Scheduled(fixedDelayString = "${app.dispatch.retry-interval-ms:15000}")
    public void retryUnassignedReadyOrders() {
        List<OrderEntity> waitingOrders = orderRepository.findByStatusOrderByCreatedAtAsc(OrderStatus.READY_FOR_PICKUP);
        if (waitingOrders.isEmpty()) {
            return;
        }

        log.debug("Retrying dispatch for {} READY_FOR_PICKUP order(s)", waitingOrders.size());
        for (OrderEntity order : waitingOrders) {
            if (order.getRider() == null) {
                dispatchService.assignRiderToOrder(order.getId());
            }
        }
    }
}