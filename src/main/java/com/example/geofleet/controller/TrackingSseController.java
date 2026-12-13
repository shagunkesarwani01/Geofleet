package com.example.geofleet.controller;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.enums.Role;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.security.CustomUserDetails;
import com.example.geofleet.service.impl.OrderTrackingSseService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class TrackingSseController {

    private final OrderRepository orderRepository;
    private final OrderTrackingSseService sseService;

    @GetMapping(value = "/{orderId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Transactional(readOnly = true)
    public SseEmitter streamOrderUpdates(@PathVariable Long orderId,
                                         @AuthenticationPrincipal CustomUserDetails currentUser,
                                         jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found."));

        if (!canSubscribe(order, currentUser)) {
            throw new AccessDeniedException("You are not authorized to subscribe to this order stream.");
        }

        return sseService.subscribe(orderId);
    }

    private boolean canSubscribe(OrderEntity order, CustomUserDetails user) {
        if (user.getRole() == Role.ROLE_ADMIN) {
            return true;
        }
        if (order.getCustomer().getId().equals(user.getId())) {
            return true;
        }
        if (order.getRestaurant().getOwner().getId().equals(user.getId())) {
            return true;
        }
        return order.getRider() != null && order.getRider().getUser().getId().equals(user.getId());
    }
}