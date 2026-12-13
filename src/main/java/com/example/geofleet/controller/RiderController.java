package com.example.geofleet.controller;

import com.example.geofleet.dtos.LocationUpdateRequestDto;
import com.example.geofleet.dtos.LocationUpdateResponseDto;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.security.CustomUserDetails;
import com.example.geofleet.service.contract.DeliveryService;
import com.example.geofleet.service.contract.RiderLocationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
@RequiredArgsConstructor
public class RiderController {

    private final RiderRepository riderRepository;
    private final RiderLocationService riderLocationService;
    private final DeliveryService deliveryService;
    private final OrderRepository orderRepository;

    @GetMapping("/rider/dashboard")
    @Transactional(readOnly = true)         // ADDED @Transactional(readOnly = true) FOR LAZY RELATIONS
    public String riderDashboard(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        RiderEntity rider = riderRepository.findByUserId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Rider profile not found."));

        Hibernate.initialize(rider.getUser());

        List<OrderEntity> activeDeliveries = deliveryService.getActiveRiderDeliveries(currentUser.getId());
        // ==================== INITIALIZE CUSTOMER & ITEMS FOR SWIGGY-STYLE CARD ====================
        activeDeliveries.forEach(d -> {
            Hibernate.initialize(d.getCustomer());
            Hibernate.initialize(d.getRestaurant());
            Hibernate.initialize(d.getItems());
        });

        long completedTrips = orderRepository.findByRiderIdAndStatusInOrderByCreatedAtDesc(
                rider.getId(), List.of(OrderStatus.DELIVERED)
        ).size();
        // ===========================================================================================

        model.addAttribute("rider", rider);
        model.addAttribute("activeDeliveries", activeDeliveries);
        model.addAttribute("completedTrips", completedTrips);
        return "rider/rider-dashboard";
    }

    @PostMapping("/rider/status")
    public String toggleAvailability(@RequestParam RiderStatus targetStatus,
                                     @AuthenticationPrincipal CustomUserDetails currentUser,
                                     RedirectAttributes redirectAttributes) {
        riderLocationService.toggleRiderAvailability(currentUser.getId(), targetStatus);
        redirectAttributes.addFlashAttribute("successMessage", "Rider status updated to " + targetStatus + ".");
        return "redirect:/rider/dashboard";
    }

    @PostMapping("/rider/location")
    public String updateLocationForm(@RequestParam double latitude,
                                     @RequestParam double longitude,
                                     @AuthenticationPrincipal CustomUserDetails currentUser,
                                     RedirectAttributes redirectAttributes) {
        riderLocationService.updateRiderCoordinates(currentUser.getId(), latitude, longitude);
        redirectAttributes.addFlashAttribute("successMessage",
                String.format("GPS Ping synced: (%.4f, %.4f)", latitude, longitude));
        return "redirect:/rider/dashboard";
    }

    /**
     * JSON endpoint used by the Rider Dashboard's automated GPS route simulator
     * to stream telemetry pings every 2 seconds without full page reloads.
     */
    @PostMapping("/api/rider/location")
    @ResponseBody
    public ResponseEntity<LocationUpdateResponseDto> updateLocationAsync(
            @Valid @RequestBody LocationUpdateRequestDto request,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        RiderEntity updated = riderLocationService.updateRiderCoordinates(
                currentUser.getId(), request.latitude(), request.longitude()
        );

        LocationUpdateResponseDto response = new LocationUpdateResponseDto(
                updated.getId(),
                updated.getStatus().name(),
                updated.getLastLat(),
                updated.getLastLng()
        );
        return ResponseEntity.ok(response);
    }

    @PostMapping("/rider/deliveries/{orderId}/status")
    public String updateDeliveryStatus(@PathVariable Long orderId,
                                       @RequestParam OrderStatus nextStatus,
                                       @AuthenticationPrincipal CustomUserDetails currentUser,
                                       RedirectAttributes redirectAttributes) {
        deliveryService.updateDeliveryStatus(orderId, nextStatus, currentUser.getId());
        String msg = nextStatus == OrderStatus.DELIVERED
                ? "Order #" + orderId + " delivered! You are back ONLINE in the Redis dispatch pool."
                : "Order #" + orderId + " marked PICKED_UP.";
        redirectAttributes.addFlashAttribute("successMessage", msg);
        return "redirect:/rider/dashboard";
    }
}