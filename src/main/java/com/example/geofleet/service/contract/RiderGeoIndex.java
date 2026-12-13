package com.example.geofleet.service.contract;

import java.util.List;

public interface RiderGeoIndex {

    /**
     * Adds or updates an active rider's coordinates in the spatial index.
     */
    void updateRiderLocation(Long riderId, double latitude, double longitude);

    /**
     * Removes a rider from the active spatial pool (e.g., when status becomes OFFLINE or BUSY).
     */
    void removeRider(Long riderId);

    /**
     * Queries riders within the given radius, sorted nearest-first.
     * Must return an empty list (never null) if no riders are within range.
     */
    List<RiderDistance> findNearestRiders(double latitude, double longitude, double radiusKm, int limit);

    record RiderDistance(Long riderId, double distanceKm) {}
}