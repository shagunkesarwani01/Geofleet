package com.example.geofleet.config;

import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.service.contract.RiderLocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisGeoWarmupRunner {

    private final RiderRepository riderRepository;
    private final RiderLocationService riderLocationService;

    @Order(2)
    @EventListener(ApplicationReadyEvent.class)
    public void warmupRedisGeoIndex() {
        List<RiderEntity> onlineRiders = riderRepository.findByStatus(RiderStatus.ONLINE);
        int syncedCount = 0;

        for (RiderEntity rider : onlineRiders) {
            if (rider.getLastLat() != null && rider.getLastLng() != null) {
                riderLocationService.syncRiderToGeoIndex(rider.getId(), rider.getLastLat(), rider.getLastLng());
                syncedCount++;
            }
        }
        log.info("Redis Geo Warmup completed: synced {} ONLINE rider(s) into active_riders.", syncedCount);
    }
}