package com.labguard.model;

import com.labguard.exception.InvalidSpecException;

import java.util.ArrayList;
import java.util.List;

/**
 * Represents a laboratory sample batch undergoing quality-control testing and QA release review.
 */
public class SampleBatch {

    private final String sampleCode;
    private final String batchNumber;
    private final String sampleType;
    private BatchStatus status;
    private final List<QcReading> readings;

    public SampleBatch(String sampleCode, String batchNumber, String sampleType) {
        if (sampleCode == null || sampleCode.isBlank()) {
            throw new InvalidSpecException("Sample code must not be blank.");
        }
        if (batchNumber == null || batchNumber.isBlank()) {
            throw new InvalidSpecException("Batch number must not be blank.");
        }
        if (sampleType == null || sampleType.isBlank()) {
            throw new InvalidSpecException("Sample type must not be blank.");
        }

        this.sampleCode = sampleCode.trim();
        this.batchNumber = batchNumber.trim();
        this.sampleType = sampleType.trim();
        this.status = BatchStatus.RECEIVED;
        this.readings = new ArrayList<>();
    }

    public String getSampleCode() {
        return sampleCode;
    }

    public String getBatchNumber() {
        return batchNumber;
    }

    public String getSampleType() {
        return sampleType;
    }

    public synchronized BatchStatus getStatus() {
        return status;
    }

    public synchronized void setStatus(BatchStatus status) {
        if (status == null) {
            throw new InvalidSpecException("Batch status must not be null.");
        }
        this.status = status;
    }

    public synchronized List<QcReading> getReadings() {
        return List.copyOf(readings);
    }

    public synchronized void addReading(QcReading reading) {
        if (reading == null) {
            throw new InvalidSpecException("QC reading must not be null.");
        }
        this.readings.add(reading);
    }

    public synchronized boolean hasReadings() {
        return !readings.isEmpty();
    }

    public synchronized boolean hasOosReading() {
        return readings.stream().anyMatch(reading -> reading.specResult() == SpecResult.OOS);
    }

    public synchronized long getOosCount() {
        return readings.stream().filter(reading -> reading.specResult() == SpecResult.OOS).count();
    }

    public synchronized boolean isFinalized() {
        return status == BatchStatus.APPROVED || status == BatchStatus.REJECTED;
    }
}
