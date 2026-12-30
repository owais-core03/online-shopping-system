package com.team5.onlineshopping.inventory.repository;

import com.team5.onlineshopping.common.enums.ReservationStatus;
import com.team5.onlineshopping.inventory.entity.StockReservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface StockReservationRepository extends JpaRepository<StockReservation, Long> {

    Optional<StockReservation> findByReservationCode(String reservationCode);

    Optional<StockReservation> findByCheckoutReference(String checkoutReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM StockReservation r WHERE r.checkoutReference = :checkoutReference")
    Optional<StockReservation> findByCheckoutReferenceForUpdate(@Param("checkoutReference") String checkoutReference);

    List<StockReservation> findByCustomerId(Long customerId);

    Optional<StockReservation> findTopByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<StockReservation> findByStatusAndExpiresAtBefore(ReservationStatus status, Instant now);

    @Query("SELECT r.id FROM StockReservation r WHERE r.status = :status AND r.expiresAt < :now")
    List<Long> findIdsByStatusAndExpiresAtBefore(@Param("status") ReservationStatus status, @Param("now") Instant now);
}
