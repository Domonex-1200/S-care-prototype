package com.scare.backend.domain.user;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BodyMeasurementRepository extends JpaRepository<BodyMeasurement, Long> {
    List<BodyMeasurement> findByUserIdOrderByMeasuredOnAsc(long userId);
    Optional<BodyMeasurement> findByUserIdAndMeasuredOn(long userId, LocalDate measuredOn);

    @Modifying
    @Query("delete from BodyMeasurement m where m.user.id = :userId")
    void deleteAllForUser(@Param("userId") long userId);
}
