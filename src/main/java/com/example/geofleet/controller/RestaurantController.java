package com.example.geofleet.controller;

import com.example.geofleet.dtos.MenuItemRequestDto;
import com.example.geofleet.entities.MenuItemEntity;
import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.entities.RestaurantEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.MenuItemRepository;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.RestaurantRepository;
import com.example.geofleet.security.CustomUserDetails;
import com.example.geofleet.service.contract.FileStorageService;
import com.example.geofleet.service.contract.KitchenOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

@Controller
@RequestMapping("/restaurant")
@RequiredArgsConstructor
public class RestaurantController {

    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final KitchenOrderService kitchenOrderService;
    private final FileStorageService fileStorageService;
    private final OrderRepository orderRepository;

    @GetMapping("/orders")
    @Transactional(readOnly = true)
    public String kitchenDashboard(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        RestaurantEntity restaurant = restaurantRepository.findByOwnerId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant profile not found."));

        List<OrderEntity> onlyActiveOrders = kitchenOrderService.getActiveRestaurantOrders(currentUser.getId())
                .stream()
                .filter(o -> o.getStatus() != OrderStatus.DELIVERED && o.getStatus() != OrderStatus.CANCELLED)
                .toList();

        // ==================== INITIALIZE LAZY RELATIONS & COMPUTE KITCHEN KPIS ====================
        onlyActiveOrders.forEach(o -> {
            Hibernate.initialize(o.getCustomer());
            Hibernate.initialize(o.getItems());
            if (o.getRider() != null) {
                Hibernate.initialize(o.getRider().getUser());
            }
        });

        List<OrderEntity> deliveredOrders = orderRepository.findByRestaurantIdAndStatusInOrderByCreatedAtAsc(
                restaurant.getId(), List.of(OrderStatus.DELIVERED)
        );
        BigDecimal completedRevenue = deliveredOrders.stream()
                .map(OrderEntity::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // ==========================================================================================

        model.addAttribute("restaurant", restaurant);
        model.addAttribute("activeOrders", onlyActiveOrders);
        model.addAttribute("completedCount", deliveredOrders.size());
        model.addAttribute("completedRevenue", completedRevenue);
        model.addAttribute("menuItems", menuItemRepository.findByRestaurantId(restaurant.getId()));
        return "restaurant/kitchen-dashboard";
    }

    // ==================== ADDED LIVE STORE OPEN / CLOSE TOGGLE ENDPOINT ====================
    @PostMapping("/toggle-open")
    @Transactional
    public String toggleStoreOpen(@AuthenticationPrincipal CustomUserDetails currentUser,
                                  RedirectAttributes redirectAttributes) {
        RestaurantEntity restaurant = restaurantRepository.findByOwnerId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant profile not found."));

        restaurant.setOpen(!restaurant.isOpen());
        restaurantRepository.save(restaurant);

        redirectAttributes.addFlashAttribute("successMessage",
                restaurant.getName() + " is now " + (restaurant.isOpen() ? "OPEN & Accepting Orders." : "CLOSED."));
        return "redirect:/restaurant/orders";
    }
    // =======================================================================================

    @PostMapping("/orders/{orderId}/status")
    public String updateOrderStatus(@PathVariable Long orderId,
                                    @RequestParam OrderStatus nextStatus,
                                    @AuthenticationPrincipal CustomUserDetails currentUser,
                                    RedirectAttributes redirectAttributes) {
        kitchenOrderService.advanceOrderStatus(orderId, nextStatus, currentUser.getId());
        String msg = nextStatus == OrderStatus.READY_FOR_PICKUP
                ? "Order #" + orderId + " marked READY! Fleet dispatch triggered automatically."
                : "Order #" + orderId + " updated to " + nextStatus + ".";
        redirectAttributes.addFlashAttribute("successMessage", msg);
        return "redirect:/restaurant/orders";
    }

    @GetMapping("/menu/new")
    public String addMenuItemForm(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {

        RestaurantEntity restaurant = restaurantRepository.findByOwnerId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant profile not found."));
        model.addAttribute("restaurant", restaurant);

        model.addAttribute("menuItemRequest", new MenuItemRequestDto());
        return "restaurant/add-menu-item";
    }

    @PostMapping("/menu")
    @Transactional
    public String createMenuItem(@Valid @ModelAttribute("menuItemRequest") MenuItemRequestDto request,
                                 BindingResult bindingResult,
                                 @RequestParam(value = "imageFile", required = false) MultipartFile imageFile,
                                 @AuthenticationPrincipal CustomUserDetails currentUser,
                                 Model model,
                                 RedirectAttributes redirectAttributes) {

        RestaurantEntity restaurant = restaurantRepository.findByOwnerId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant profile not found."));

        if (bindingResult.hasErrors()) {

            model.addAttribute("restaurant", restaurant);
            return "restaurant/add-menu-item";
        }

        String imageUrl = fileStorageService.storeMenuImage(imageFile, restaurant.getId());

        MenuItemEntity menuItem = MenuItemEntity.builder()
                .restaurant(restaurant)
                .name(request.getName().trim())
                .description(request.getDescription() != null ? request.getDescription().trim() : null)
                .price(request.getPrice())
                .imageUrl(imageUrl)
                .available(true)
                .build();

        menuItemRepository.save(menuItem);
        redirectAttributes.addFlashAttribute("successMessage", "Menu item '" + menuItem.getName() + "' added.");
        return "redirect:/restaurant/orders";
    }

    @PostMapping("/menu/{itemId}/toggle")
    @Transactional
    public String toggleItemAvailability(@PathVariable Long itemId,
                                         @AuthenticationPrincipal CustomUserDetails currentUser,
                                         RedirectAttributes redirectAttributes) {
        MenuItemEntity item = menuItemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Menu item not found."));

        if (!item.getRestaurant().getOwner().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Unauthorized menu modification.");
        }

        item.setAvailable(!item.isAvailable());
        menuItemRepository.save(item);
        redirectAttributes.addFlashAttribute("successMessage", item.getName() + " marked " + (item.isAvailable() ? "Available" : "Unavailable") + ".");
        return "redirect:/restaurant/orders";
    }

    @PostMapping("/menu/{itemId}/update")
    @Transactional
    public String updateMenuItem(@PathVariable Long itemId,
                                 @RequestParam String name,
                                 @RequestParam BigDecimal price,
                                 @RequestParam(value = "imageFile", required = false) MultipartFile imageFile,
                                 @AuthenticationPrincipal CustomUserDetails currentUser,
                                 RedirectAttributes redirectAttributes) {
        MenuItemEntity item = menuItemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Menu item not found."));

        if (!item.getRestaurant().getOwner().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Unauthorized menu modification.");
        }

        item.setName(name.trim());
        item.setPrice(price);

        if (imageFile != null && !imageFile.isEmpty()) {
            String newImageUrl = fileStorageService.storeMenuImage(imageFile, item.getRestaurant().getId());
            item.setImageUrl(newImageUrl);
        }

        menuItemRepository.save(item);
        redirectAttributes.addFlashAttribute("successMessage", "Dish '" + item.getName() + "' updated successfully!");
        return "redirect:/restaurant/orders";
    }

    // ==================== ADDED DELETE MENU ITEM ENDPOINT ====================
    @PostMapping("/menu/{itemId}/delete")
    @Transactional
    public String deleteMenuItem(@PathVariable Long itemId,
                                 @AuthenticationPrincipal CustomUserDetails currentUser,
                                 RedirectAttributes redirectAttributes) {
        MenuItemEntity item = menuItemRepository.findById(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Menu item not found."));

        if (!item.getRestaurant().getOwner().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Unauthorized menu modification.");
        }

        try {
            menuItemRepository.delete(item);
            menuItemRepository.flush();
            redirectAttributes.addFlashAttribute("successMessage", "Dish '" + item.getName() + "' deleted permanently.");
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Cannot delete '" + item.getName() + "' because it is linked to existing orders. Switch it to Out of Stock instead.");
        }
        return "redirect:/restaurant/orders";
    }
}