package com.labguard.service;

import com.labguard.exception.InvalidSpecException;
import com.labguard.model.QcReading;
import com.labguard.model.SpecResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QcRuleEngineTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-05-10T10:15:30Z");
    private QcRuleEngine ruleEngine;

    @BeforeEach
    void setUp() {
        ruleEngine = new QcRuleEngine(Clock.fixed(FIXED_TIME, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Normal in-spec reading evaluates to PASS")
    void normalInSpecReadingReturnsPass() {
        QcReading reading = ruleEngine.evaluateAndCreateReading(
                "pH",
                "pH",
                new BigDecimal("7.00"),
                new BigDecimal("6.50"),
                new BigDecimal("7.50"),
                "A. Sharma"
        );

        assertEquals(SpecResult.PASS, reading.specResult());
        assertEquals(FIXED_TIME, reading.recordedAt());
        assertEquals("pH", reading.testName());
    }

    @Test
    @DisplayName("Exact lower boundary (measuredValue == minSpec) evaluates to PASS")
    void exactLowerBoundaryReturnsPass() {
        SpecResult result = ruleEngine.evaluateSpec(
                new BigDecimal("6.50"),
                new BigDecimal("6.50"),
                new BigDecimal("7.50")
        );

        assertEquals(SpecResult.PASS, result);
    }

    @Test
    @DisplayName("Exact upper boundary (measuredValue == maxSpec) evaluates to PASS")
    void exactUpperBoundaryReturnsPass() {
        SpecResult result = ruleEngine.evaluateSpec(
                new BigDecimal("7.50"),
                new BigDecimal("6.50"),
                new BigDecimal("7.50")
        );

        assertEquals(SpecResult.PASS, result);
    }

    @Test
    @DisplayName("Measured value below minSpec evaluates to OOS")
    void belowMinSpecReturnsOos() {
        SpecResult result = ruleEngine.evaluateSpec(
                new BigDecimal("6.49"),
                new BigDecimal("6.50"),
                new BigDecimal("7.50")
        );

        assertEquals(SpecResult.OOS, result);
    }

    @Test
    @DisplayName("Measured value above maxSpec evaluates to OOS")
    void aboveMaxSpecReturnsOos() {
        SpecResult result = ruleEngine.evaluateSpec(
                new BigDecimal("7.51"),
                new BigDecimal("6.50"),
                new BigDecimal("7.50")
        );

        assertEquals(SpecResult.OOS, result);
    }

    @Test
    @DisplayName("Invalid spec range (minSpec > maxSpec) throws InvalidSpecException")
    void invalidSpecRangeThrowsInvalidSpecException() {
        assertThrows(InvalidSpecException.class, () ->
                ruleEngine.evaluateAndCreateReading(
                        "Viscosity",
                        "cP",
                        new BigDecimal("15.0"),
                        new BigDecimal("20.0"),
                        new BigDecimal("10.0"),
                        "A. Sharma"
                )
        );
    }

    @Test
    @DisplayName("Null reading passed to evaluate throws InvalidSpecException")
    void nullReadingThrowsInvalidSpecException() {
        assertThrows(InvalidSpecException.class, () -> ruleEngine.evaluate(null));
    }

    @Test
    @DisplayName("Blank test name throws InvalidSpecException")
    void blankTestNameThrowsInvalidSpecException() {
        assertThrows(InvalidSpecException.class, () ->
                ruleEngine.evaluateAndCreateReading(
                        "   ",
                        "%",
                        new BigDecimal("99.0"),
                        new BigDecimal("98.0"),
                        new BigDecimal("102.0"),
                        "A. Sharma"
                )
        );
    }
}
