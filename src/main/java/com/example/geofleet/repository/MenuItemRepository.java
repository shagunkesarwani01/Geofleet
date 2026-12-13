package com.example.geofleet.repository;

import com.example.geofleet.entities.MenuItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MenuItemRepository extends JpaRepository<MenuItemEntity, Long> {

    List<MenuItemEntity> findByRestaurantIdAndAvailableTrue(Long restaurantId);

    List<MenuItemEntity> findByRestaurantId(Long restaurantId);
}