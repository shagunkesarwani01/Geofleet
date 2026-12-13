package com.example.geofleet.controller;

import com.example.geofleet.dtos.OrderCreateRequestDto;
import com.example.geofleet.entities.MenuItemEntity;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.RestaurantEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.MenuItemRepository;
import com.example.geofleet.repository.OrderStatusHistoryRepository;
import com.example.geofleet.repository.RestaurantRepository;
import com.example.geofleet.security.CustomUserDetails;
import com.example.geofleet.service.contract.CustomerOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/customer")
@RequiredArgsConstructor
public class CustomerController {

    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final CustomerOrderService customerOrderService;

    @GetMapping("/restaurants")
    @Transactional(readOnly = true)
    public String browseRestaurants(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        List<RestaurantEntity> restaurants = restaurantRepository.findByIsOpenTrue();
        List<OrderEntity> orders = customerOrderService.getCustomerOrders(currentUser.getId());

        // ==================== INITIALIZE LAZY FIELDS & EXTRACT LIVE ACTIVE ORDER ====================
        orders.forEach(o -> {
            Hibernate.initialize(o.getRestaurant());
            o.getItems().forEach(item -> Hibernate.initialize(item.getMenuItem()));
            if (o.getRider() != null) {
                Hibernate.initialize(o.getRider().getUser());
            }
        });

        OrderEntity activeOrder = orders.stream()
                .filter(o -> o.getStatus() != OrderStatus.DELIVERED && o.getStatus() != OrderStatus.CANCELLED)
                .findFirst()
                .orElse(null);

        model.addAttribute("activeOrder", activeOrder);
        model.addAttribute("customerLat", 25.4448);
        model.addAttribute("customerLng", 81.8432);
        // ============================================================================================

        model.addAttribute("restaurants", restaurants);
        model.addAttribute("orders", orders);
        return "customer/restaurants";
    }

    @GetMapping("/restaurants/{restaurantId}")
    public String viewMenu(@PathVariable Long restaurantId, Model model) {
        RestaurantEntity restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found."));

        List<MenuItemEntity> menuItems = menuItemRepository.findByRestaurantIdAndAvailableTrue(restaurantId);

        OrderCreateRequestDto orderRequest = new OrderCreateRequestDto();
        orderRequest.setRestaurantId(restaurantId);
        orderRequest.setIdempotencyKey(UUID.randomUUID().toString());
        // Default drop location near Civil Lines, Prayagraj (~1.1 km from Sangam Spice Kitchen)
        orderRequest.setDeliveryAddress("24 Hastings Road, Ashok Nagar, Prayagraj");
        orderRequest.setDeliveryLat(25.4448);
        orderRequest.setDeliveryLng(81.8432);
        for (MenuItemEntity item : menuItems) {
            orderRequest.getQuantities().put(item.getId(), 0);
        }

        model.addAttribute("restaurant", restaurant);
        model.addAttribute("menuItems", menuItems);
        model.addAttribute("orderRequest", orderRequest);
        return "customer/menu";
    }

    @PostMapping("/orders")
    public String placeOrder(@Valid @ModelAttribute("orderRequest") OrderCreateRequestDto request,
                             BindingResult bindingResult,
                             @AuthenticationPrincipal CustomUserDetails currentUser,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Please provide valid delivery details and select at least one item.");
            return "redirect:/customer/restaurants/" + request.getRestaurantId();
        }

        OrderEntity order = customerOrderService.placeOrder(request, currentUser.getId());
        redirectAttributes.addFlashAttribute("successMessage", "Order #" + order.getId() + " placed successfully!");
        return "redirect:/customer/orders/" + order.getId() + "/track";
    }

    @PostMapping("/orders/{orderId}/cancel")
    public String cancelOrder(@PathVariable Long orderId,
                              @AuthenticationPrincipal CustomUserDetails currentUser,
                              RedirectAttributes redirectAttributes) {
        customerOrderService.cancelOrder(orderId, currentUser.getId());
        redirectAttributes.addFlashAttribute("successMessage", "Order #" + orderId + " has been cancelled.");
        return "redirect:/customer/restaurants";
    }

    @GetMapping("/orders/{orderId}/track")
    @Transactional(readOnly = true)
    public String trackOrder(@PathVariable Long orderId,
                             @AuthenticationPrincipal CustomUserDetails currentUser,
                             Model model) {
        OrderEntity order = customerOrderService.getCustomerOrderDetails(orderId, currentUser.getId());

        // Initialize lazy relations cleanly before session closes (spring.jpa.open-in-view=false)
        Hibernate.initialize(order.getRestaurant());
        order.getItems().forEach(item -> Hibernate.initialize(item.getMenuItem()));
        if (order.getRider() != null) {
            Hibernate.initialize(order.getRider().getUser());
        }

        model.addAttribute("order", order);
        model.addAttribute("historyList", historyRepository.findByOrderIdOrderByChangedAtAsc(orderId));
        return "customer/track-order";
    }
}