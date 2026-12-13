package com.example.geofleet.service;

import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.UserRepository;
import com.example.geofleet.service.contract.RiderLocationService;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class LiveLocationService {

    public record LiveMarkerDto(String id, String name, String role, double lat, double lng) {}

    private final StringRedisTemplate redisTemplate;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RiderLocationService riderLocationService;

    private static final List<String> ROLES = List.of("CUSTOMER", "RESTAURANT", "KITCHEN", "RIDER");

    public LiveLocationService(StringRedisTemplate redisTemplate,
                               OrderRepository orderRepository,
                               UserRepository userRepository,
                               RiderLocationService riderLocationService) {
        this.redisTemplate = redisTemplate;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.riderLocationService = riderLocationService;
    }

    public void updateLocation(String role, String userId, String displayName, double lat, double lng) {
        String normalizedRole = role.toUpperCase();
        String geoKey = "geo:" + normalizedRole;
        String metaKey = "geo:meta:" + normalizedRole + ":" + userId;

        redisTemplate.opsForGeo().add(geoKey, new Point(lng, lat), userId);
        redisTemplate.opsForValue().set(metaKey, displayName, Duration.ofMinutes(5));

        // ==================== SYNC LIVE RIDER GPS TO DISPATCH GEO INDEX ====================
        if ("RIDER".equals(normalizedRole)) {
            userRepository.findByEmail(userId).ifPresent(user ->
                    riderLocationService.updateRiderCoordinates(user.getId(), lat, lng)
            );
        }
    }

    // ==================== ADDED @Transactional(readOnly = true) TO FIX LAZY PROXY ERROR ====================
    @Transactional(readOnly = true)
    public List<LiveMarkerDto> getLocationsForUser(String currentUsername, String currentRole) {
        String viewerRole = currentRole.toUpperCase();
        List<LiveMarkerDto> result = new ArrayList<>();

        for (String targetRole : ROLES) {
            String geoKey = "geo:" + targetRole;
            Set<String> memberIds = redisTemplate.opsForZSet().range(geoKey, 0, -1);
            if (memberIds == null || memberIds.isEmpty()) continue;

            for (String userId : memberIds) {
                String displayName = redisTemplate.opsForValue().get("geo:meta:" + targetRole + ":" + userId);
                if (displayName == null) {
                    redisTemplate.opsForGeo().remove(geoKey, userId);
                    continue;
                }

                if (!canViewMarker(viewerRole, currentUsername, targetRole, userId)) {
                    continue;
                }

                List<Point> points = redisTemplate.opsForGeo().position(geoKey, userId);
                if (points != null && !points.isEmpty() && points.get(0) != null) {
                    Point p = points.get(0);
                    result.add(new LiveMarkerDto(
                            targetRole + "_" + userId,
                            displayName,
                            targetRole,
                            p.getY(),
                            p.getX()
                    ));
                }
            }
        }
        return result;
    }

    private boolean canViewMarker(String viewerRole, String viewerUsername, String targetRole, String targetUsername) {
        boolean isSelf = viewerRole.equals(targetRole) && viewerUsername.equals(targetUsername);

        return switch (viewerRole) {
            case "ADMIN" -> true;

            case "CUSTOMER" -> isSelf
                    || targetRole.equals("RESTAURANT")
                    || targetRole.equals("KITCHEN")
                    || (targetRole.equals("RIDER") && hasAssignedRiderForCustomer(viewerUsername, targetUsername));

            case "RESTAURANT", "KITCHEN" -> isSelf
                    || targetRole.equals("RIDER")
                    || (targetRole.equals("CUSTOMER") && hasActiveOrderWithRestaurant(viewerUsername, targetUsername));

            case "RIDER" -> isSelf
                    || targetRole.equals("RESTAURANT")
                    || targetRole.equals("KITCHEN")
                    || targetRole.equals("CUSTOMER");

            default -> isSelf;
        };
    }

    // Check karega ki customer ka is restaurant par koi active (non-delivered) order hai ya nahi
    private boolean hasActiveOrderWithRestaurant(String restaurantOwnerEmail, String customerEmail) {
        return orderRepository.existsByRestaurantOwnerEmailIgnoreCaseAndCustomerEmailIgnoreCaseAndStatusNotIn(
                restaurantOwnerEmail,
                customerEmail,
                List.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED)
        );
    }

    private boolean hasAssignedRiderForCustomer(String customerEmail, String riderEmail) {
        return orderRepository.existsByCustomerEmailIgnoreCaseAndRiderUserEmailIgnoreCaseAndStatusIn(
                customerEmail,
                riderEmail,
                List.of(OrderStatus.RIDER_ASSIGNED, OrderStatus.PICKED_UP)
        );
    }
}