package com.example.geofleet.service.impl;

import com.example.geofleet.service.contract.RiderGeoIndex;
import com.example.geofleet.service.contract.RiderSelectionStrategy;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Primary
@RequiredArgsConstructor
public class NearestRiderStrategy implements RiderSelectionStrategy {

    private final RiderGeoIndex riderGeoIndex;

    @Override
    public List<Long> rankCandidateRiders(double restaurantLat, double restaurantLng, double radiusKm, int maxCandidates) {
        return riderGeoIndex.findNearestRiders(restaurantLat, restaurantLng, radiusKm, maxCandidates)
                .stream()
                .map(RiderGeoIndex.RiderDistance::riderId)
                .toList();
    }
}