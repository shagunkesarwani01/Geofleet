package com.example.geofleet;

import com.example.geofleet.dtos.OrderCreateRequestDto;
import com.example.geofleet.entities.MenuItemEntity;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.RestaurantEntity;
import com.example.geofleet.entities.UserEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.exception.RateLimitExceededException;
import com.example.geofleet.repository.MenuItemRepository;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.RestaurantRepository;
import com.example.geofleet.repository.UserRepository;
import com.example.geofleet.service.contract.CustomerOrderService;
import com.example.geofleet.service.contract.DispatchService;
import com.example.geofleet.service.contract.KitchenOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class GeoFleetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private MenuItemRepository menuItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private CustomerOrderService customerOrderService;
    @Autowired private KitchenOrderService kitchenOrderService;
    @Autowired private DispatchService dispatchService;
    @Autowired private StringRedisTemplate redisTemplate;

    @AfterEach
    void cleanupRateLimitKeys() {
        var keys = redisTemplate.keys("rate_limit:swl:*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    // 1. RBAC Security Integration Test (Customer cannot access the Admin page)
    @Test
    @WithUserDetails("customer@geofleet.com")
    void customerShouldBeForbiddenFromAdminFleetDashboard() throws Exception {
        mockMvc.perform(get("/admin/fleet"))
                .andExpect(status().isForbidden());
    }

    // 2. End-to-End Order + Redis Geospatial Nearest-Rider Dispatch Test
    @Test
    void shouldPlaceOrderAndAutoAssignNearestRiderFromRedisGeo() {
        UserEntity customer = userRepository.findByEmail("customer@geofleet.com").orElseThrow();
        RestaurantEntity restaurant = restaurantRepository.findAll().get(0);
        MenuItemEntity item = menuItemRepository.findByRestaurantIdAndAvailableTrue(restaurant.getId()).get(0);

        OrderCreateRequestDto req = new OrderCreateRequestDto();
        req.setRestaurantId(restaurant.getId());
        req.setDeliveryAddress("Civil Lines, Prayagraj");
        req.setDeliveryLat(25.4448);
        req.setDeliveryLng(81.8432);
        req.setIdempotencyKey(UUID.randomUUID().toString());
        req.setQuantities(Map.of(item.getId(), 1));

        // Step 1: Customer places the order (saved in MySQL)
        OrderEntity placed = customerOrderService.placeOrder(req, customer.getId());
        assertEquals(OrderStatus.PLACED, placed.getStatus());

        // Step 2: Kitchen advances order status -> READY_FOR_PICKUP
        Long ownerId = restaurant.getOwner().getId();
        kitchenOrderService.advanceOrderStatus(placed.getId(), OrderStatus.ACCEPTED, ownerId);
        kitchenOrderService.advanceOrderStatus(placed.getId(), OrderStatus.PREPARING, ownerId);
        kitchenOrderService.advanceOrderStatus(placed.getId(), OrderStatus.READY_FOR_PICKUP, ownerId);

        // Step 3: Assigns the nearest rider using Redis GEOSEARCH + Pessimistic Lock
        Optional<Long> assignedRiderId = dispatchService.assignRiderToOrder(placed.getId());
        assertTrue(assignedRiderId.isPresent());

        OrderEntity updated = orderRepository.findById(placed.getId()).orElseThrow();
        assertEquals(OrderStatus.RIDER_ASSIGNED, updated.getStatus());
        assertNotNull(updated.getRider());
    }

    // 3. Real Redis Lua Sliding Window Rate Limiter Integration Test (5 orders/min limit)
    @Test
    void shouldBlockSixthOrderWithinOneMinuteViaRedisLuaScript() {
        UserEntity customer = userRepository.findByEmail("customer@geofleet.com").orElseThrow();
        RestaurantEntity restaurant = restaurantRepository.findAll().get(0);
        MenuItemEntity item = menuItemRepository.findByRestaurantIdAndAvailableTrue(restaurant.getId()).get(0);

        for (int i = 1; i <= 5; i++) {
            OrderCreateRequestDto req = new OrderCreateRequestDto();
            req.setRestaurantId(restaurant.getId());
            req.setDeliveryAddress("Prayagraj");
            req.setDeliveryLat(25.44);
            req.setDeliveryLng(81.84);
            req.setIdempotencyKey("idem-" + UUID.randomUUID());
            req.setQuantities(Map.of(item.getId(), 1));

            customerOrderService.placeOrder(req, customer.getId());
        }

        // 6th distinct order within 1 minute should be blocked
        OrderCreateRequestDto sixthReq = new OrderCreateRequestDto();
        sixthReq.setRestaurantId(restaurant.getId());
        sixthReq.setDeliveryAddress("Prayagraj");
        sixthReq.setDeliveryLat(25.44);
        sixthReq.setDeliveryLng(81.84);
        sixthReq.setIdempotencyKey("idem-" + UUID.randomUUID());
        sixthReq.setQuantities(Map.of(item.getId(), 1));

        assertThrows(RateLimitExceededException.class, () ->
                customerOrderService.placeOrder(sixthReq, customer.getId())
        );
    }
}