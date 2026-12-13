package com.example.geofleet.config;

import com.example.geofleet.entities.*;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.enums.Role;
import com.example.geofleet.repository.*;
import com.example.geofleet.service.contract.RiderLocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final RestaurantRepository restaurantRepository;
    private final MenuItemRepository menuItemRepository;
    private final RiderRepository riderRepository;
    private final RiderLocationService riderLocationService;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(String... args) {
        if (userRepository.count() > 0) {
            return;
        }

        String encodedPassword = passwordEncoder.encode("password123");

        // 1. Admin
        userRepository.save(UserEntity.builder()
                .name("System Admin")
                .email("admin@geofleet.com")
                .password(encodedPassword)
                .phone("9000000001")
                .role(Role.ROLE_ADMIN)
                .enabled(true)
                .build());

        // 2. Customer
        userRepository.save(UserEntity.builder()
                .name("Shagun Customer")
                .email("customer@geofleet.com")
                .password(encodedPassword)
                .phone("9000000002")
                .role(Role.ROLE_CUSTOMER)
                .enabled(true)
                .build());

        // 3. Restaurants + Menus
        UserEntity owner1 = userRepository.save(UserEntity.builder()
                .name("Chef Rajesh")
                .email("kitchen1@geofleet.com")
                .password(encodedPassword)
                .phone("9000000003")
                .role(Role.ROLE_RESTAURANT)
                .enabled(true)
                .build());

        RestaurantEntity rest1 = restaurantRepository.save(RestaurantEntity.builder()
                .owner(owner1)
                .name("Sangam Spice Kitchen")
                .address("MG Marg, Civil Lines, Prayagraj")
                .latitude(25.4358)
                .longitude(81.8464)
                .isOpen(true)
                .build());

        menuItemRepository.saveAll(List.of(
                MenuItemEntity.builder().restaurant(rest1).name("Paneer Tikka Masala").description("Chargrilled cottage cheese in rich tomato gravy").price(new BigDecimal("240.00")).available(true).build(),
                MenuItemEntity.builder().restaurant(rest1).name("Hyderabadi Veg Dum Biryani").description("Aromatic basmati rice with saffron and raita").price(new BigDecimal("210.00")).available(true).build(),
                MenuItemEntity.builder().restaurant(rest1).name("Butter Garlic Naan (2 pcs)").description("Tandoor-baked flatbread brushed with garlic butter").price(new BigDecimal("85.00")).available(true).build()
        ));

        UserEntity owner2 = userRepository.save(UserEntity.builder()
                .name("Chef Meera")
                .email("kitchen2@geofleet.com")
                .password(encodedPassword)
                .phone("9000000004")
                .role(Role.ROLE_RESTAURANT)
                .enabled(true)
                .build());

        RestaurantEntity rest2 = restaurantRepository.save(RestaurantEntity.builder()
                .owner(owner2)
                .name("Civil Lines Bistro")
                .address("Subhash Chowk, Prayagraj")
                .latitude(25.4512)
                .longitude(81.8335)
                .isOpen(true)
                .build());

        menuItemRepository.saveAll(List.of(
                MenuItemEntity.builder().restaurant(rest2).name("Smoky Margherita Pizza").description("Wood-fired sourdough base with fresh basil").price(new BigDecimal("299.00")).available(true).build(),
                MenuItemEntity.builder().restaurant(rest2).name("Crispy Peri-Peri Burger").description("Double patty with jalapeno cheese sauce").price(new BigDecimal("179.00")).available(true).build()
        ));

        // 4. Riders positioned around Prayagraj for immediate 3-5 km GEOSEARCH demos
        seedRider("Arjun Verma", "rider1@geofleet.com", "9000000011", "UP70-AB-1001", 25.4370, 81.8475, encodedPassword); // ~0.2 km from Rest 1
        seedRider("Vikram Singh", "rider2@geofleet.com", "9000000012", "UP70-CD-2002", 25.4420, 81.8410, encodedPassword); // ~0.9 km from Rest 1
        seedRider("Rohit Tiwari", "rider3@geofleet.com", "9000000013", "UP70-EF-3003", 25.4525, 81.8350, encodedPassword); // ~0.2 km from Rest 2
        seedRider("Aman Yadav", "rider4@geofleet.com", "9000000014", "UP70-GH-4004", 25.4250, 81.8600, encodedPassword); // ~1.8 km from Rest 1

        log.info("Demo seed data loaded: 1 Admin, 1 Customer, 2 Restaurants, 4 Online Riders (password: password123)");
    }

    private void seedRider(String name, String email, String phone, String vehicle, double lat, double lng, String encodedPassword) {
        UserEntity riderUser = userRepository.save(UserEntity.builder()
                .name(name)
                .email(email)
                .password(encodedPassword)
                .phone(phone)
                .role(Role.ROLE_RIDER)
                .enabled(true)
                .build());

        RiderEntity rider = riderRepository.save(RiderEntity.builder()
                .user(riderUser)
                .vehicleNumber(vehicle)
                .status(RiderStatus.ONLINE)
                .lastLat(lat)
                .lastLng(lng)
                .lastUpdatedAt(LocalDateTime.now())
                .build());

        riderLocationService.syncRiderToGeoIndex(rider.getId(), lat, lng);
    }
}