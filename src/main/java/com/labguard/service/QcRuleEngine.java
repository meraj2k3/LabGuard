package com.labguard.service;

import com.labguard.exception.InvalidSpecException;
import com.labguard.model.QcReading;
import com.labguard.model.SpecResult;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure business-rule engine for validating QC specifications and determining
 * whether a measured laboratory value is in-spec ({@link SpecResult#PASS})
 * or Out-of-Spec ({@link SpecResult#OOS}).
 */
public class QcRuleEngine {

    private final Clock clock;

    public QcRuleEngine() {
        this(Clock.systemUTC());
    }

    public QcRuleEngine(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "Clock must not be null.");
    }

    /**
     * Evaluates a measured numeric value against inclusive specification bounds {@code [minSpec, maxSpec]}.
     *
     * <p>Business rules:
     * <ul>
     *   <li>Throws {@link InvalidSpecException} if any numeric argument is null or if {@code minSpec > maxSpec}.</li>
     *   <li>Returns {@link SpecResult#PASS} when {@code measuredValue >= minSpec && measuredValue <= maxSpec}.</li>
     *   <li>Returns {@link SpecResult#OOS} when {@code measuredValue < minSpec || measuredValue > maxSpec}.</li>
     * </ul>
     *
     * @param measuredValue observed test measurement
     * @param minSpec       inclusive lower specification bound
     * @param maxSpec       inclusive upper specification bound
     * @return {@link SpecResult#PASS} or {@link SpecResult#OOS}
     */
    public SpecResult evaluateSpec(BigDecimal measuredValue, BigDecimal minSpec, BigDecimal maxSpec) {
        if (measuredValue == null) {
            throw new InvalidSpecException("Measured value must not be null.");
        }
        if (minSpec == null || maxSpec == null) {
            throw new InvalidSpecException("Minimum and maximum specification limits must not be null.");
        }
        if (minSpec.compareTo(maxSpec) > 0) {
            throw new InvalidSpecException(
                    "Invalid specification range: minSpec (" + minSpec + ") cannot be greater than maxSpec (" + maxSpec + ")."
            );
        }

        boolean withinLowerBound = measuredValue.compareTo(minSpec) >= 0;
        boolean withinUpperBound = measuredValue.compareTo(maxSpec) <= 0;
        return (withinLowerBound && withinUpperBound) ? SpecResult.PASS : SpecResult.OOS;
    }

    /**
     * Evaluates an existing {@link QcReading} against its specification bounds.
     * Rejects null readings or invalid specifications by throwing {@link InvalidSpecException}.
     *
     * @param reading the QC reading to evaluate
     * @return {@link SpecResult#PASS} or {@link SpecResult#OOS}
     */
    public SpecResult evaluate(QcReading reading) {
        if (reading == null) {
            throw new InvalidSpecException("QC reading must not be null.");
        }
        if (reading.testName() == null || reading.testName().isBlank()) {
            throw new InvalidSpecException("Test name must not be blank.");
        }
        return evaluateSpec(reading.measuredValue(), reading.minSpec(), reading.maxSpec());
    }

    /**
     * Validates all inputs, evaluates the measurement against {@code [minSpec, maxSpec]},
     * and constructs a timestamped, immutable {@link QcReading}.
     *
     * @param testName      name of the analytical test (e.g., "pH", "Assay Purity")
     * @param unit          unit of measurement (e.g., "pH", "%", "CFU/mL")
     * @param measuredValue observed measurement value
     * @param minSpec       inclusive lower specification limit
     * @param maxSpec       inclusive upper specification limit
     * @param analystName   name or ID of the lab analyst recording the reading
     * @return immutable {@link QcReading} with its computed {@link SpecResult}
     */
    public QcReading evaluateAndCreateReading(
            String testName,
            String unit,
            BigDecimal measuredValue,
            BigDecimal minSpec,
            BigDecimal maxSpec,
            String analystName
    ) {
        if (testName == null || testName.isBlank()) {
            throw new InvalidSpecException("Test name must not be blank.");
        }
        if (unit == null || unit.isBlank()) {
            throw new InvalidSpecException("Measurement unit must not be blank.");
        }
        if (analystName == null || analystName.isBlank()) {
            throw new InvalidSpecException("Analyst name must not be blank.");
        }

        SpecResult result = evaluateSpec(measuredValue, minSpec, maxSpec);
        return new QcReading(
                testName,
                unit,
                measuredValue,
                minSpec,
                maxSpec,
                result,
                analystName,
                Instant.now(clock)
        );
    }
}
