package com.example.geofleet.controller;

import com.example.geofleet.dtos.FleetSummaryDto;
import com.example.geofleet.entities.RestaurantEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.entities.UserEntity;
import com.example.geofleet.enums.OrderStatus;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.enums.Role;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.MenuItemRepository;
import com.example.geofleet.repository.OrderRepository;
import com.example.geofleet.repository.RestaurantRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.repository.UserRepository;
import com.example.geofleet.service.contract.DispatchService;
import com.example.geofleet.service.contract.RiderGeoIndex;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final RiderRepository riderRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final DispatchService dispatchService;
    private final RiderGeoIndex riderGeoIndex;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @GetMapping("/fleet")
    @Transactional(readOnly = true)
    public String fleetMonitor(Model model) {
        List<OrderStatus> activeStatuses = List.of(
                OrderStatus.PLACED,
                OrderStatus.ACCEPTED,
                OrderStatus.PREPARING,
                OrderStatus.READY_FOR_PICKUP,
                OrderStatus.RIDER_ASSIGNED,
                OrderStatus.PICKED_UP
        );

        FleetSummaryDto summary = new FleetSummaryDto(
                riderRepository.countByStatus(RiderStatus.ONLINE),
                riderRepository.countByStatus(RiderStatus.BUSY),
                riderRepository.countByStatus(RiderStatus.OFFLINE),
                orderRepository.findByStatusInOrderByCreatedAtDesc(activeStatuses).size(),
                orderRepository.countByStatus(OrderStatus.READY_FOR_PICKUP)
        );

        List<RiderEntity> riders = riderRepository.findAll();
        riders.forEach(r -> Hibernate.initialize(r.getUser()));

        List<RestaurantEntity> restaurants = restaurantRepository.findAll();
        restaurants.forEach(rest -> Hibernate.initialize(rest.getOwner()));

        List<UserEntity> customers = userRepository.findAll().stream()
                .filter(u -> u.getRole().name().contains("CUSTOMER"))
                .toList();

        model.addAttribute("summary", summary);
        model.addAttribute("riders", riders);
        model.addAttribute("restaurants", restaurants);
        model.addAttribute("customers", customers);
        model.addAttribute("activeOrders", orderRepository.findByStatusInOrderByCreatedAtDesc(activeStatuses));
        model.addAttribute("totalOrdersCount", orderRepository.count());
        return "admin/fleet-monitor";
    }

    @PostMapping("/orders/{orderId}/retry-dispatch")
    public String manualRetryDispatch(@PathVariable Long orderId, RedirectAttributes redirectAttributes) {
        Optional<Long> assignedRiderId = dispatchService.assignRiderToOrder(orderId);
        if (assignedRiderId.isPresent()) {
            redirectAttributes.addFlashAttribute("successMessage",
                    "Order #" + orderId + " assigned to Rider #" + assignedRiderId.get() + ".");
        } else {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "No ONLINE riders available within 5 km radius for Order #" + orderId + ".");
        }
        return "redirect:/admin/fleet";
    }

    // ==================== CUSTOMER CREATE, UPDATE, BLACKLIST & DELETE ====================
    @PostMapping("/customers")
    @Transactional
    public String createCustomer(@RequestParam String name,
                                 @RequestParam String email,
                                 @RequestParam String phone,
                                 @RequestParam String password,
                                 RedirectAttributes redirectAttributes) {
        if (emailExists(email, null)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already registered: " + email);
            return "redirect:/admin/fleet";
        }

        UserEntity customer = UserEntity.builder()
                .name(name.trim())
                .email(email.trim().toLowerCase())
                .phone(phone.trim())
                .password(passwordEncoder.encode(password))
                .role(resolveRole("CUSTOMER"))
                .enabled(true)
                .build();

        userRepository.save(customer);
        redirectAttributes.addFlashAttribute("successMessage", "Customer '" + customer.getName() + "' added.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/customers/{id}/update")
    @Transactional
    public String updateCustomer(@PathVariable Long id,
                                 @RequestParam String name,
                                 @RequestParam String email,
                                 @RequestParam String phone,
                                 @RequestParam(defaultValue = "false") boolean enabled,
                                 @RequestParam(required = false) String password,
                                 RedirectAttributes redirectAttributes) {
        UserEntity customer = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));

        if (emailExists(email, id)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already in use: " + email);
            return "redirect:/admin/fleet";
        }

        customer.setName(name.trim());
        customer.setEmail(email.trim().toLowerCase());
        customer.setPhone(phone.trim());
        customer.setEnabled(enabled);
        if (password != null && !password.isBlank()) {
            customer.setPassword(passwordEncoder.encode(password));
        }

        userRepository.save(customer);
        redirectAttributes.addFlashAttribute("successMessage", "Customer '" + customer.getName() + "' updated.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/customers/{id}/toggle-blacklist")
    @Transactional
    public String toggleCustomerBlacklist(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        UserEntity customer = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        customer.setEnabled(!customer.isEnabled());
        userRepository.save(customer);

        redirectAttributes.addFlashAttribute("successMessage",
                customer.isEnabled()
                        ? "Customer '" + customer.getName() + "' restored to ACTIVE."
                        : "Customer '" + customer.getName() + "' BLACKLISTED (login suspended).");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/customers/{id}/delete")
    public String deleteCustomer(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        UserEntity customer = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found."));
        try {
            userRepository.delete(customer);
            redirectAttributes.addFlashAttribute("successMessage", "Customer '" + customer.getName() + "' deleted permanently.");
        } catch (DataIntegrityViolationException ex) {
            customer.setEnabled(false);
            userRepository.save(customer);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Customer '" + customer.getName() + "' has past order records and cannot be hard-deleted. Account has been BLACKLISTED instead.");
        }
        return "redirect:/admin/fleet";
    }


    // ==================== RESTAURANT CREATE, UPDATE, BLACKLIST & DELETE ====================
    @PostMapping("/restaurants")
    @Transactional
    public String createRestaurant(@RequestParam String restaurantName,
                                   @RequestParam String address,
                                   @RequestParam(defaultValue = "25.4358") Double latitude,
                                   @RequestParam(defaultValue = "81.8464") Double longitude,
                                   @RequestParam String ownerName,
                                   @RequestParam String email,
                                   @RequestParam String phone,
                                   @RequestParam String password,
                                   RedirectAttributes redirectAttributes) {
        if (emailExists(email, null)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already registered: " + email);
            return "redirect:/admin/fleet";
        }

        UserEntity owner = UserEntity.builder()
                .name(ownerName.trim())
                .email(email.trim().toLowerCase())
                .phone(phone.trim())
                .password(passwordEncoder.encode(password))
                .role(resolveRole("RESTAURANT"))
                .enabled(true)
                .build();
        userRepository.save(owner);

        RestaurantEntity restaurant = RestaurantEntity.builder()
                .owner(owner)
                .name(restaurantName.trim())
                .address(address.trim())
                .latitude(latitude)
                .longitude(longitude)
                .isOpen(true)
                .build();
        restaurantRepository.save(restaurant);

        redirectAttributes.addFlashAttribute("successMessage", "Restaurant '" + restaurant.getName() + "' created.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/restaurants/{id}/update")
    @Transactional
    public String updateRestaurant(@PathVariable Long id,
                                   @RequestParam String restaurantName,
                                   @RequestParam String address,
                                   @RequestParam(defaultValue = "false") boolean isOpen,
                                   @RequestParam String ownerName,
                                   @RequestParam String email,
                                   @RequestParam String phone,
                                   @RequestParam(required = false) String password,
                                   RedirectAttributes redirectAttributes) {
        RestaurantEntity restaurant = restaurantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found."));

        UserEntity owner = restaurant.getOwner();
        if (emailExists(email, owner.getId())) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already in use: " + email);
            return "redirect:/admin/fleet";
        }

        owner.setName(ownerName.trim());
        owner.setEmail(email.trim().toLowerCase());
        owner.setPhone(phone.trim());
        if (password != null && !password.isBlank()) {
            owner.setPassword(passwordEncoder.encode(password));
        }
        userRepository.save(owner);

        restaurant.setName(restaurantName.trim());
        restaurant.setAddress(address.trim());
        restaurant.setOpen(isOpen);
        restaurantRepository.save(restaurant);

        redirectAttributes.addFlashAttribute("successMessage", "Restaurant '" + restaurant.getName() + "' updated.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/restaurants/{id}/toggle-blacklist")
    @Transactional
    public String toggleRestaurantBlacklist(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        RestaurantEntity restaurant = restaurantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found."));
        UserEntity owner = restaurant.getOwner();

        boolean nextState = !owner.isEnabled();
        owner.setEnabled(nextState);
        restaurant.setOpen(nextState);
        userRepository.save(owner);
        restaurantRepository.save(restaurant);

        redirectAttributes.addFlashAttribute("successMessage",
                nextState
                        ? "Restaurant '" + restaurant.getName() + "' UNBLOCKED & reopened."
                        : "Restaurant '" + restaurant.getName() + "' BLACKLISTED (store closed & owner suspended).");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/restaurants/{id}/delete")
    public String deleteRestaurant(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        RestaurantEntity restaurant = restaurantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant not found."));
        UserEntity owner = restaurant.getOwner();
        String name = restaurant.getName();

        try {
            menuItemRepository.deleteAll(menuItemRepository.findByRestaurantId(id));
            restaurantRepository.delete(restaurant);
            userRepository.delete(owner);
            redirectAttributes.addFlashAttribute("successMessage", "Restaurant '" + name + "' deleted permanently.");
        } catch (DataIntegrityViolationException ex) {
            owner.setEnabled(false);
            restaurant.setOpen(false);
            userRepository.save(owner);
            restaurantRepository.save(restaurant);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Restaurant '" + name + "' has historical orders and cannot be hard-deleted. Store & owner have been BLACKLISTED instead.");
        }
        return "redirect:/admin/fleet";
    }


    // ==================== RIDER CREATE, UPDATE, BLACKLIST & DELETE ====================
    @PostMapping("/riders")
    @Transactional
    public String createRider(@RequestParam String name,
                              @RequestParam String email,
                              @RequestParam String phone,
                              @RequestParam String vehicleNumber,
                              @RequestParam String password,
                              RedirectAttributes redirectAttributes) {
        if (emailExists(email, null)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already registered: " + email);
            return "redirect:/admin/fleet";
        }

        UserEntity riderUser = UserEntity.builder()
                .name(name.trim())
                .email(email.trim().toLowerCase())
                .phone(phone.trim())
                .password(passwordEncoder.encode(password))
                .role(resolveRole("RIDER"))
                .enabled(true)
                .build();
        userRepository.save(riderUser);

        RiderEntity rider = RiderEntity.builder()
                .user(riderUser)
                .vehicleNumber(vehicleNumber.trim().toUpperCase())
                .status(RiderStatus.ONLINE)
                .build();
        riderRepository.save(rider);

        redirectAttributes.addFlashAttribute("successMessage", "Rider '" + riderUser.getName() + "' onboarded.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/riders/{id}/update")
    @Transactional
    public String updateRider(@PathVariable Long id,
                              @RequestParam String name,
                              @RequestParam String email,
                              @RequestParam String phone,
                              @RequestParam String vehicleNumber,
                              @RequestParam RiderStatus status,
                              @RequestParam(required = false) String password,
                              RedirectAttributes redirectAttributes) {
        RiderEntity rider = riderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found."));

        UserEntity riderUser = rider.getUser();
        if (emailExists(email, riderUser.getId())) {
            redirectAttributes.addFlashAttribute("errorMessage", "Email already in use: " + email);
            return "redirect:/admin/fleet";
        }

        riderUser.setName(name.trim());
        riderUser.setEmail(email.trim().toLowerCase());
        riderUser.setPhone(phone.trim());
        if (password != null && !password.isBlank()) {
            riderUser.setPassword(passwordEncoder.encode(password));
        }
        userRepository.save(riderUser);

        rider.setVehicleNumber(vehicleNumber.trim().toUpperCase());
        rider.setStatus(status);
        riderRepository.save(rider);

        if (status != RiderStatus.ONLINE) {
            riderGeoIndex.removeRider(rider.getId());
        } else if (rider.getLastLat() != null && rider.getLastLng() != null) {
            riderGeoIndex.updateRiderLocation(rider.getId(), rider.getLastLat(), rider.getLastLng());
        }

        redirectAttributes.addFlashAttribute("successMessage", "Rider '" + riderUser.getName() + "' updated.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/riders/{id}/toggle-blacklist")
    @Transactional
    public String toggleRiderBlacklist(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        RiderEntity rider = riderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found."));
        UserEntity riderUser = rider.getUser();

        boolean nextState = !riderUser.isEnabled();
        riderUser.setEnabled(nextState);
        if (!nextState) {
            rider.setStatus(RiderStatus.OFFLINE);
            riderGeoIndex.removeRider(rider.getId());
        }
        userRepository.save(riderUser);
        riderRepository.save(rider);

        redirectAttributes.addFlashAttribute("successMessage",
                nextState
                        ? "Rider '" + riderUser.getName() + "' UNBLOCKED."
                        : "Rider '" + riderUser.getName() + "' BLACKLISTED & evicted from Redis Geo pool.");
        return "redirect:/admin/fleet";
    }

    @PostMapping("/riders/{id}/delete")
    public String deleteRider(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        RiderEntity rider = riderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rider not found."));
        UserEntity riderUser = rider.getUser();
        String name = riderUser.getName();

        try {
            riderGeoIndex.removeRider(id);
            riderRepository.delete(rider);
            userRepository.delete(riderUser);
            redirectAttributes.addFlashAttribute("successMessage", "Rider '" + name + "' deleted permanently.");
        } catch (DataIntegrityViolationException ex) {
            riderUser.setEnabled(false);
            rider.setStatus(RiderStatus.OFFLINE);
            userRepository.save(riderUser);
            riderRepository.save(rider);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Rider '" + name + "' has completed/assigned deliveries and cannot be hard-deleted. Rider has been BLACKLISTED & removed from Redis pool instead.");
        }
        return "redirect:/admin/fleet";
    }
    // ==================================================================================

    private boolean emailExists(String email, Long excludeUserId) {
        String normalized = email.trim().toLowerCase();
        return userRepository.findByEmail(normalized)
                .map(existingUser -> excludeUserId == null || !existingUser.getId().equals(excludeUserId))
                .orElse(false);
    }

    private Role resolveRole(String keyword) {
        return Arrays.stream(Role.values())
                .filter(r -> r.name().toUpperCase().contains(keyword))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Role not found for: " + keyword));
    }
}