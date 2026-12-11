package com.labguard.model;

import com.labguard.exception.InvalidSpecException;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Immutable, validated quality-control reading recorded for a sample batch.
 */
public record QcReading(
        String testName,
        String unit,
        BigDecimal measuredValue,
        BigDecimal minSpec,
        BigDecimal maxSpec,
        SpecResult specResult,
        String analystName,
        Instant recordedAt
) {
    public QcReading {
        if (testName == null || testName.isBlank()) {
            throw new InvalidSpecException("Test name must not be blank.");
        }
        if (unit == null || unit.isBlank()) {
            throw new InvalidSpecException("Measurement unit must not be blank.");
        }
        if (measuredValue == null) {
            throw new InvalidSpecException("Measured value must not be null.");
        }
        if (minSpec == null || maxSpec == null) {
            throw new InvalidSpecException("Minimum and maximum specification limits must not be null.");
        }
        if (minSpec.compareTo(maxSpec) > 0) {
            throw new InvalidSpecException(
                    "Invalid specification range: minSpec (" + minSpec + ") cannot exceed maxSpec (" + maxSpec + ")."
            );
        }
        if (specResult == null) {
            throw new InvalidSpecException("Specification result must not be null.");
        }
        if (analystName == null || analystName.isBlank()) {
            throw new InvalidSpecException("Analyst name must not be blank.");
        }
        if (recordedAt == null) {
            throw new InvalidSpecException("Recorded timestamp must not be null.");
        }

        testName = testName.trim();
        unit = unit.trim();
        analystName = analystName.trim();
    }
}
