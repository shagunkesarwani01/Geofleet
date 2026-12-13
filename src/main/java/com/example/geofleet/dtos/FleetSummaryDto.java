package com.example.geofleet.dtos;

public record FleetSummaryDto(
        long onlineRidersCount,
        long busyRidersCount,
        long offlineRidersCount,
        long activeOrdersCount,
        long unassignedReadyOrdersCount
) {}