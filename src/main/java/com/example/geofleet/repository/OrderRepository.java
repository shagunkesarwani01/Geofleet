package com.example.geofleet.repository;

import com.example.geofleet.entities.OrderEntity;
import com.example.geofleet.enums.OrderStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<OrderEntity, Long> {

    Optional<OrderEntity> findByIdempotencyKey(String idempotencyKey);

    @Query("SELECT o FROM OrderEntity o JOIN FETCH o.restaurant WHERE o.id = :orderId")
    Optional<OrderEntity> findByIdWithRestaurant(@Param("orderId") Long orderId);

    @EntityGraph(attributePaths = {"restaurant", "rider", "rider.user"})
    List<OrderEntity> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    @EntityGraph(attributePaths = {"customer", "rider", "rider.user", "items", "items.menuItem"})
    List<OrderEntity> findByRestaurantIdAndStatusInOrderByCreatedAtAsc(Long restaurantId, Collection<OrderStatus> statuses);

    @EntityGraph(attributePaths = {"customer", "restaurant", "items", "items.menuItem"})
    List<OrderEntity> findByRiderIdAndStatusInOrderByCreatedAtDesc(Long riderId, Collection<OrderStatus> statuses);

    @EntityGraph(attributePaths = {"customer", "restaurant", "rider", "rider.user"})
    List<OrderEntity> findByStatusInOrderByCreatedAtDesc(Collection<OrderStatus> statuses);

    List<OrderEntity> findByStatusOrderByCreatedAtAsc(OrderStatus status);

    long countByStatus(OrderStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "2000"))
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :orderId")
    Optional<OrderEntity> findByIdWithLock(@Param("orderId") Long orderId);

    boolean existsByRestaurantOwnerEmailIgnoreCaseAndCustomerEmailIgnoreCaseAndStatusNotIn(
            String ownerEmail,
            String customerEmail,
            Collection<OrderStatus> statuses
    );

    boolean existsByCustomerEmailIgnoreCaseAndRiderUserEmailIgnoreCaseAndStatusIn(
            String customerEmail,
            String riderEmail,
            Collection<OrderStatus> statuses
    );
}