package com.example.geofleet.dtos;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashMap;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
public class OrderCreateRequestDto {

    @NotNull(message = "RestaurantEntity ID is required")
    private Long restaurantId;

    @NotBlank(message = "Delivery address is required")
    @Size(max = 255)
    private String deliveryAddress;

    @NotNull(message = "Delivery latitude is required")
    @DecimalMin(value = "-90.0")
    @DecimalMax(value = "90.0")
    private Double deliveryLat;

    @NotNull(message = "Delivery longitude is required")
    @DecimalMin(value = "-180.0")
    @DecimalMax(value = "180.0")
    private Double deliveryLng;

    @NotBlank(message = "Idempotency key is required")
    private String idempotencyKey;

    /**
     * Map of menuItemId -> quantity selected from the Thymeleaf menu form.
     */
    @NotEmpty(message = "Select at least one menu item")
    private Map<Long, Integer> quantities = new HashMap<>();
}