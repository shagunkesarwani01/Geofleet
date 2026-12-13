package com.example.geofleet.service.contract;

import java.util.List;

public interface RiderSelectionStrategy {

    /**
     * Returns an ordered list of candidate rider IDs eligible for assignment.
     * Liskov Substitution Contract: Implementations must never return null
     * (return an empty list when no candidates match) and must not mutate external state.
     */
    List<Long> rankCandidateRiders(double restaurantLat, double restaurantLng, double radiusKm, int maxCandidates);
}
