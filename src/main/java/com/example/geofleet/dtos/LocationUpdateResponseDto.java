package com.example.geofleet.dtos;

public record LocationUpdateResponseDto(
        Long riderId,
        String status,
        Double latitude,
        Double longitude
) {}