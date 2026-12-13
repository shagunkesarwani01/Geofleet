package com.example.geofleet.repository;

import com.example.geofleet.entities.RestaurantEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RestaurantRepository extends JpaRepository<RestaurantEntity, Long> {

    Optional<RestaurantEntity> findByOwnerId(Long ownerId);

    List<RestaurantEntity> findByIsOpenTrue();
}