package com.scare.backend.domain.user;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import com.scare.backend.global.security.JwtPrincipal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BodyMeasurementService {
    private final UserService users;
    private final BodyMeasurementRepository measurements;

    public BodyMeasurementService(UserService users, BodyMeasurementRepository measurements) {
        this.users = users;
        this.measurements = measurements;
    }

    public List<BodyMeasurementValues> list(JwtPrincipal principal) {
        return listFor(users.currentUser(principal).getId());
    }

    @Transactional
    public BodyMeasurementValues create(JwtPrincipal principal, BodyMeasurementValues values) {
        var user = users.currentUserForWrite(principal);
        requireValid(values);
        if (measurements.findByUserIdAndMeasuredOn(user.getId(), values.date()).isPresent()) throw conflict();
        return measurements.save(new BodyMeasurement(user, values)).values();
    }

    @Transactional
    public BodyMeasurementValues edit(JwtPrincipal principal, LocalDate original, BodyMeasurementValues values) {
        var user = users.currentUserForWrite(principal);
        requireValid(values);
        var entry = requireEntry(user.getId(), original);
        if (!original.equals(values.date()) && measurements.findByUserIdAndMeasuredOn(user.getId(), values.date()).isPresent())
            throw conflict();
        entry.replace(values);
        return entry.values();
    }

    @Transactional
    public void delete(JwtPrincipal principal, LocalDate date) {
        var user = users.currentUserForWrite(principal);
        measurements.findByUserIdAndMeasuredOn(user.getId(), date).ifPresent(measurements::delete);
    }

    @Transactional
    public void importExisting(JwtPrincipal principal, List<BodyMeasurementValues> values) {
        var user = users.currentUserForWrite(principal);
        Set<LocalDate> known = new HashSet<>();
        for (var value : values) {
            requireValid(value);
            if (!known.add(value.date())) throw new ApiException(ErrorCode.VALIDATION_ERROR, "Duplicate dates in import.");
        }
        for (var value : values) {
            if (measurements.findByUserIdAndMeasuredOn(user.getId(), value.date()).isEmpty())
                measurements.save(new BodyMeasurement(user, value));
        }
    }

    private List<BodyMeasurementValues> listFor(long userId) {
        return measurements.findByUserIdOrderByMeasuredOnAsc(userId).stream().map(BodyMeasurement::values).toList();
    }

    private BodyMeasurement requireEntry(long userId, LocalDate date) {
        return measurements.findByUserIdAndMeasuredOn(userId, date).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "BODY_MEASUREMENT_NOT_FOUND", "Measurement does not exist."));
    }

    private static void requireValid(BodyMeasurementValues values) {
        if (values == null || !values.valid()) throw new ApiException(ErrorCode.VALIDATION_ERROR, "Invalid body measurement.");
    }

    private static ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "BODY_MEASUREMENT_EXISTS", "Measurement already exists for this date.");
    }
}
