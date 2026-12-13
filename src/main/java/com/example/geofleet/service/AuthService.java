package com.example.geofleet.service;

import com.example.geofleet.dtos.OtpVerifyRequestDto;
import com.example.geofleet.dtos.RegisterRequestDto;
import com.example.geofleet.entities.RestaurantEntity;
import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.entities.UserEntity;
import com.example.geofleet.enums.RiderStatus;
import com.example.geofleet.enums.Role;
import com.example.geofleet.exception.ResourceNotFoundException;
import com.example.geofleet.repository.RestaurantRepository;
import com.example.geofleet.repository.RiderRepository;
import com.example.geofleet.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final OtpService otpService;

    @Transactional
    public String registerUser(RegisterRequestDto dto) {
        String normalizedEmail = dto.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("An account with this email already exists.");
        }
        if (dto.getRole() == Role.ROLE_ADMIN) {
            throw new IllegalArgumentException("Admin accounts cannot be self-registered.");
        }

        UserEntity user = UserEntity.builder()
                .name(dto.getName().trim())
                .email(normalizedEmail)
                .password(passwordEncoder.encode(dto.getPassword()))
                .phone(dto.getPhone().trim())
                .role(dto.getRole())
                .enabled(false)
                .build();

        UserEntity savedUser = userRepository.save(user);

        if (dto.getRole() == Role.ROLE_RESTAURANT) {
            validateRestaurantFields(dto);
            RestaurantEntity restaurant = RestaurantEntity.builder()
                    .owner(savedUser)
                    .name(dto.getRestaurantName().trim())
                    .address(dto.getRestaurantAddress().trim())
                    .latitude(dto.getRestaurantLat())
                    .longitude(dto.getRestaurantLng())
                    .isOpen(true)
                    .build();
            restaurantRepository.save(restaurant);
        } else if (dto.getRole() == Role.ROLE_RIDER) {
            if (dto.getVehicleNumber() == null || dto.getVehicleNumber().isBlank()) {
                throw new IllegalArgumentException("Vehicle number is required for Rider registration.");
            }
            RiderEntity rider = RiderEntity.builder()
                    .user(savedUser)
                    .vehicleNumber(dto.getVehicleNumber().trim().toUpperCase())
                    .status(RiderStatus.OFFLINE)
                    .build();
            riderRepository.save(rider);
        }

        return otpService.generateAndSendOtp(normalizedEmail);
    }

    @Transactional
    public void verifyAccountOtp(OtpVerifyRequestDto dto) {
        String normalizedEmail = dto.getEmail().trim().toLowerCase();
        UserEntity user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User account not found for email: " + normalizedEmail));

        if (user.isEnabled()) {
            return;
        }

        otpService.verifyOtp(normalizedEmail, dto.getOtp());
        user.setEnabled(true);
        userRepository.save(user);
    }

    public String resendOtp(String email) {
        String normalizedEmail = email.trim().toLowerCase();
        UserEntity user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User account not found for email: " + normalizedEmail));

        if (user.isEnabled()) {
            throw new IllegalArgumentException("Account is already verified. Please log in.");
        }
        return otpService.generateAndSendOtp(normalizedEmail);
    }

    private void validateRestaurantFields(RegisterRequestDto dto) {
        if (dto.getRestaurantName() == null || dto.getRestaurantName().isBlank()
                || dto.getRestaurantAddress() == null || dto.getRestaurantAddress().isBlank()
                || dto.getRestaurantLat() == null || dto.getRestaurantLng() == null) {
            throw new IllegalArgumentException("RestaurantEntity name, address, latitude, and longitude are required.");
        }
    }
}