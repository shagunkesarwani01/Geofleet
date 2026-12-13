package com.example.geofleet.dtos;

import com.example.geofleet.enums.Role;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class RegisterRequestDto {

    @NotBlank(message = "Full name is required")
    @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
    private String name;

    @NotBlank(message = "Email is required")
    @Email(message = "Enter a valid email address")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 6, max = 64, message = "Password must be at least 6 characters")
    private String password;

    @NotBlank(message = "Phone number is required")
    @Pattern(regexp = "^[0-9]{10,15}$", message = "Phone number must be 10 to 15 digits")
    private String phone;

    @NotNull(message = "Role selection is required")
    private Role role = Role.ROLE_CUSTOMER;

    // Optional fields populated when role == ROLE_RESTAURANT
    private String restaurantName;
    private String restaurantAddress;
    private Double restaurantLat;
    private Double restaurantLng;

    // Optional field populated when role == ROLE_RIDER
    private String vehicleNumber;
}