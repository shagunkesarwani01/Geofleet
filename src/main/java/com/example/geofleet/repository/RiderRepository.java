package com.example.geofleet.repository;

import com.example.geofleet.entities.RiderEntity;
import com.example.geofleet.enums.RiderStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RiderRepository extends JpaRepository<RiderEntity, Long> {

    Optional<RiderEntity> findByUserId(Long userId);

    List<RiderEntity> findByStatus(RiderStatus status);

    long countByStatus(RiderStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "2000"))
    @Query("SELECT r FROM RiderEntity r WHERE r.id = :riderId")
    Optional<RiderEntity> findByIdWithLock(@Param("riderId") Long riderId);
}