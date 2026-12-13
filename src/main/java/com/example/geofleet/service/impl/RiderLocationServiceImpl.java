package com.example.geofleet.service.impl;

import com.example.geofleet.dtos.OrderTrackingEventDto;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.event.OrderStatusChangedEvent;
import com.example.geofleet.exception.OrderStateException;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.service.contract.RiderGeoIndex;
import com.example.geofleet.service.contract.RiderLocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class RiderLocationServiceImpl implements RiderLocationService {

    private final RiderRepository riderRepository;
    private final OrderRepository orderRepository;
    private final RiderGeoIndex riderGeoIndex;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    @Override
    public RiderEntity toggleRiderAvailability(Long riderUserId, RiderStatus targetStatus) {
        if (targetStatus == RiderStatus.BUSY) {
            throw new OrderStateException("Rider status cannot be manually set to BUSY.");
        }

        RiderEntity updatedRider = transactionTemplate.execute(status -> {
            RiderEntity rider = riderRepository.findByUserId(riderUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Rider profile not found."));

            if (rider.getStatus() == RiderStatus.BUSY) {
                throw new OrderStateException("Cannot change availability while an active delivery is in progress.");
            }
            if (targetStatus == RiderStatus.ONLINE && (rider.getLastLat() == null || rider.getLastLng() == null)) {
                throw new OrderStateException("Set your GPS location before going ONLINE.");
            }

            rider.setStatus(targetStatus);
            rider.setLastUpdatedAt(LocalDateTime.now());
            return riderRepository.save(rider);
        });

        if (updatedRider != null) {
            if (updatedRider.getStatus() == RiderStatus.ONLINE) {
                syncRiderToGeoIndex(updatedRider.getId(), updatedRider.getLastLat(), updatedRider.getLastLng());
            } else {
                removeRiderFromGeoIndex(updatedRider.getId());
            }
        }
        return updatedRider;
    }

    @Override
    public RiderEntity updateRiderCoordinates(Long riderUserId, double latitude, double longitude) {
        RiderEntity updatedRider = transactionTemplate.execute(status -> {
            RiderEntity rider = riderRepository.findByUserId(riderUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Rider profile not found."));

            rider.setLastLat(latitude);
            rider.setLastLng(longitude);
            rider.setLastUpdatedAt(LocalDateTime.now());
            Hibernate.initialize(rider.getUser());
            return riderRepository.save(rider);
        });

        if (updatedRider == null) {
            return null;
        }

        if (updatedRider.getStatus() == RiderStatus.ONLINE) {
            syncRiderToGeoIndex(updatedRider.getId(), latitude, longitude);
        } else if (updatedRider.getStatus() == RiderStatus.BUSY) {
            pushLiveTelemetryToActiveOrders(updatedRider, latitude, longitude);
        }
        return updatedRider;
    }

    @Override
    public void syncRiderToGeoIndex(Long riderId, double latitude, double longitude) {
        riderGeoIndex.updateRiderLocation(riderId, latitude, longitude);
    }

    @Override
    public void removeRiderFromGeoIndex(Long riderId) {
        riderGeoIndex.removeRider(riderId);
    }

    private void pushLiveTelemetryToActiveOrders(RiderEntity rider, double latitude, double longitude) {
        List<OrderEntity> activeOrders = orderRepository.findByRiderIdAndStatusInOrderByCreatedAtDesc(
                rider.getId(),
                List.of(OrderStatus.RIDER_ASSIGNED, OrderStatus.PICKED_UP)
        );

        for (OrderEntity order : activeOrders) {
            OrderTrackingEventDto telemetryEvent = new OrderTrackingEventDto(
                    order.getId(),
                    order.getStatus(),
                    "Live rider GPS updated",
                    rider.getId(),
                    rider.getUser().getName(),
                    rider.getVehicleNumber(),
                    latitude,
                    longitude,
                    Instant.now()
            );
            eventPublisher.publishEvent(new OrderStatusChangedEvent(telemetryEvent));
        }
    }
}