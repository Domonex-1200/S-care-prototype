package com.scare.backend.domain.user;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "body_measurements", uniqueConstraints = @UniqueConstraint(
        name = "body_measurements_user_date_unique", columnNames = {"user_id", "measured_on"}))
class BodyMeasurement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;
    @Column(name = "measured_on", nullable = false)
    private LocalDate measuredOn;
    private Double weightKg;
    private Double muscleKg;
    private Double bodyFatPercent;

    protected BodyMeasurement() {}

    BodyMeasurement(UserEntity user, BodyMeasurementValues values) {
        this.user = user;
        replace(values);
    }

    void replace(BodyMeasurementValues values) {
        measuredOn = values.date();
        weightKg = values.weightKg();
        muscleKg = values.muscleKg();
        bodyFatPercent = values.bodyFatPercent();
    }

    BodyMeasurementValues values() {
        return new BodyMeasurementValues(measuredOn, weightKg, muscleKg, bodyFatPercent);
    }
}
