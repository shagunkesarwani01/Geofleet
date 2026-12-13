package com.example.geofleet.service.impl;

import com.example.geofleet.dtos.OrderTrackingEventDto;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.OrderStatusHistoryEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.event.OrderStatusChangedEvent;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.OrderStatusHistoryRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.service.contract.DispatchService;
import com.example.geofleet.service.contract.RiderLocationService;
import com.example.geofleet.service.contract.RiderSelectionStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DispatchServiceImpl implements DispatchService {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final RiderSelectionStrategy riderSelectionStrategy;
    private final RiderLocationService riderLocationService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.dispatch.search-radius-km:5.0}")
    private double searchRadiusKm;

    @Value("${app.dispatch.max-candidates:5}")
    private int maxCandidates;

    @Override
    public Optional<Long> assignRiderToOrder(Long orderId) {
        OrderEntity snapshot = orderRepository.findByIdWithRestaurant(orderId).orElse(null);
        if (snapshot == null || snapshot.getStatus() != OrderStatus.READY_FOR_PICKUP || snapshot.getRider() != null) {
            return Optional.empty();
        }

        double restLat = snapshot.getRestaurant().getLatitude();
        double restLng = snapshot.getRestaurant().getLongitude();

        List<Long> candidateRiderIds = riderSelectionStrategy.rankCandidateRiders(
                restLat, restLng, searchRadiusKm, maxCandidates
        );

        if (candidateRiderIds.isEmpty()) {
            log.info("No online riders within {} km for orderId={}", searchRadiusKm, orderId);
            return Optional.empty();
        }

        for (Long candidateRiderId : candidateRiderIds) {
            try {
                OrderTrackingEventDto assignedEvent = attemptAtomicAssignment(orderId, candidateRiderId);
                if (assignedEvent != null) {
                    riderLocationService.removeRiderFromGeoIndex(candidateRiderId);
                    log.info("Assigned riderId={} to orderId={}", candidateRiderId, orderId);
                    return Optional.of(candidateRiderId);
                }
            } catch (PessimisticLockingFailureException ex) {
                log.debug("Lock contention on riderId={} for orderId={}, trying next candidate",
                        candidateRiderId, orderId);
            }
        }

        return Optional.empty();
    }

    private OrderTrackingEventDto attemptAtomicAssignment(Long orderId, Long candidateRiderId) {
        return transactionTemplate.execute(txStatus -> {
            OrderEntity lockedOrder = orderRepository.findByIdWithLock(orderId).orElse(null);
            if (lockedOrder == null
                    || lockedOrder.getStatus() != OrderStatus.READY_FOR_PICKUP
                    || lockedOrder.getRider() != null) {
                return null;
            }

            RiderEntity lockedRider = riderRepository.findByIdWithLock(candidateRiderId).orElse(null);
            if (lockedRider == null || !lockedRider.getStatus().isAvailableForDispatch()) {
                return null;
            }

            lockedRider.setStatus(RiderStatus.BUSY);
            riderRepository.save(lockedRider);

            OrderStatus previousStatus = lockedOrder.getStatus();
            lockedOrder.setRider(lockedRider);
            lockedOrder.setStatus(OrderStatus.RIDER_ASSIGNED);
            lockedOrder.setAssignedAt(LocalDateTime.now());
            orderRepository.save(lockedOrder);

            historyRepository.save(OrderStatusHistoryEntity.builder()
                    .order(lockedOrder)
                    .oldStatus(previousStatus)
                    .newStatus(OrderStatus.RIDER_ASSIGNED)
                    .changedBy("SYSTEM_DISPATCH")
                    .build());

            OrderTrackingEventDto eventDto = new OrderTrackingEventDto(
                    lockedOrder.getId(),
                    OrderStatus.RIDER_ASSIGNED,
                    "Rider " + lockedRider.getUser().getName() + " assigned (" + lockedRider.getVehicleNumber() + ")",
                    lockedRider.getId(),
                    lockedRider.getUser().getName(),
                    lockedRider.getVehicleNumber(),
                    lockedRider.getLastLat(),
                    lockedRider.getLastLng(),
                    Instant.now()
            );

            // Fires OrderEventListener automatically once this transaction commits
            eventPublisher.publishEvent(new OrderStatusChangedEvent(eventDto));
            return eventDto;
        });
    }
}