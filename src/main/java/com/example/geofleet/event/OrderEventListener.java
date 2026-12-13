package com.example.geofleet.event;

import com.example.geofleet.service.contract.DispatchService;
import com.example.geofleet.service.impl.OrderTrackingSseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventListener {

    private final OrderTrackingSseService sseService;
    private final DispatchService dispatchService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderStatusChanged(OrderStatusChangedEvent event) {
        sseService.publishUpdate(event.payload());
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderReadyForDispatch(OrderReadyForDispatchEvent event) {
        log.info("OrderReadyForDispatchEvent received after commit for orderId={}", event.orderId());
        dispatchService.assignRiderToOrder(event.orderId());
    }
}