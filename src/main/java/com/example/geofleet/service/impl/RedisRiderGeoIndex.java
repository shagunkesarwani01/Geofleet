package com.example.geofleet.service.impl;

import com.example.geofleet.service.contract.RiderGeoIndex;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisRiderGeoIndex implements RiderGeoIndex {

    public static final String ACTIVE_RIDERS_KEY = "active_riders";

    private final GeoOperations<String, String> geoOperations;

    @Override
    public void updateRiderLocation(Long riderId, double latitude, double longitude) {
        // Redis GEOADD expects (longitude, latitude) order
        geoOperations.add(ACTIVE_RIDERS_KEY, new Point(longitude, latitude), riderId.toString());
        log.debug("Redis GEOADD riderId={} -> ({}, {})", riderId, latitude, longitude);
    }

    @Override
    public void removeRider(Long riderId) {
        geoOperations.remove(ACTIVE_RIDERS_KEY, riderId.toString());
        log.debug("Redis ZREM riderId={} from {}", riderId, ACTIVE_RIDERS_KEY);
    }

    @Override
    public List<RiderDistance> findNearestRiders(double latitude, double longitude, double radiusKm, int limit) {
        GeoReference<String> center = GeoReference.fromCoordinate(longitude, latitude);
        Distance radius = new Distance(radiusKm, Metrics.KILOMETERS);
        RedisGeoCommands.GeoSearchCommandArgs args = RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                .includeDistance()
                .sortAscending()
                .limit(limit);

        GeoResults<RedisGeoCommands.GeoLocation<String>> results =
                geoOperations.search(ACTIVE_RIDERS_KEY, center, radius, args);

        if (results == null || results.getContent().isEmpty()) {
            return Collections.emptyList();
        }

        return results.getContent().stream()
                .map(this::toRiderDistance)
                .toList();
    }

    private RiderDistance toRiderDistance(GeoResult<RedisGeoCommands.GeoLocation<String>> result) {
        Long riderId = Long.parseLong(result.getContent().getName());
        double distanceKm = result.getDistance() != null ? result.getDistance().getValue() : 0.0;
        return new RiderDistance(riderId, distanceKm);
    }
}