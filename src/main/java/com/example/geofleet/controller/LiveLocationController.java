package com.example.geofleet.controller;

import com.example.geofleet.service.LiveLocationService;
import com.example.geofleet.service.LiveLocationService.LiveMarkerDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/location")
public class LiveLocationController {

    public record LocationUpdateRequest(double lat, double lng) {}

    private final LiveLocationService locationService;

    public LiveLocationController(LiveLocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/update")
    public ResponseEntity<Void> updateMyLocation(@RequestBody LocationUpdateRequest coords,
                                                 Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return ResponseEntity.status(401).build();
        }

        String username = auth.getName();
        String role = auth.getAuthorities().iterator().next().getAuthority().replace("ROLE_", "");

        locationService.updateLocation(
                role,
                username,
                username,
                coords.lat(),
                coords.lng()
        );
        return ResponseEntity.ok().build();
    }

    @GetMapping("/fleet")
    public ResponseEntity<List<LiveMarkerDto>> getLiveFleet(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return ResponseEntity.status(401).build();
        }

        String username = auth.getName();
        String role = auth.getAuthorities().iterator().next().getAuthority().replace("ROLE_", "");

        return ResponseEntity.ok(locationService.getLocationsForUser(username, role));
    }
}