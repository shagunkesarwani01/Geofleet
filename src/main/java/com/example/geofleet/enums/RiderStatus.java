package com.example.geofleet.enums;

public enum RiderStatus {
    OFFLINE,
    ONLINE,
    BUSY;

    public boolean isAvailableForDispatch() {
        return this == ONLINE;
    }
}