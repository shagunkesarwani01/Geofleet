package com.example.geofleet.service.contract;

import java.util.Optional;

public interface DispatchService {

    /**
     * Attempts to atomically lock and assign the best available rider to a READY_FOR_PICKUP order.
     * Returns the assigned rider's ID if successful, or empty if no online rider could be locked.
     */
    Optional<Long> assignRiderToOrder(Long orderId);
}