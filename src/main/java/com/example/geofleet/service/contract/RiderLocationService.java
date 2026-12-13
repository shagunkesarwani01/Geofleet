package com.example.geofleet.service.contract;

import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.RiderStatus;

public interface RiderLocationService {

    RiderEntity toggleRiderAvailability(Long riderUserId, RiderStatus targetStatus);

    RiderEntity updateRiderCoordinates(Long riderUserId, double latitude, double longitude);

    void syncRiderToGeoIndex(Long riderId, double latitude, double longitude);

    void removeRiderFromGeoIndex(Long riderId);
}