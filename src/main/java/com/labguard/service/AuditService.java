package com.labguard.service;

import com.labguard.model.AuditEntry;
import com.labguard.repository.AuditRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Creates and persists immutable {@link AuditEntry} records for laboratory traceability.
 */
public class AuditService {

    public static final String ACTION_READING_RECORDED = "READING_RECORDED";
    public static final String ACTION_OOS_DETECTED = "OOS_DETECTED";
    public static final String ACTION_STATUS_CHANGED = "STATUS_CHANGED";
    public static final String ACTION_RELEASE_BLOCKED = "RELEASE_BLOCKED";
    public static final String ACTION_QA_OVERRIDE_APPROVED = "QA_OVERRIDE_APPROVED";

    private final AuditRepository auditRepository;
    private final Clock clock;

    public AuditService(AuditRepository auditRepository) {
        this(auditRepository, Clock.systemUTC());
    }

    public AuditService(AuditRepository auditRepository, Clock clock) {
        this.auditRepository = Objects.requireNonNull(auditRepository, "AuditRepository must not be null.");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null.");
    }

    /**
     * Creates a timestamped immutable {@link AuditEntry} and saves it to the configured repository.
     *
     * @param actor      user or role performing the action
     * @param action     canonical event type (e.g., {@code READING_RECORDED}, {@code OOS_DETECTED})
     * @param sampleCode identifier of the affected sample batch
     * @param oldValue   prior value or state before the event
     * @param newValue   new value or state resulting from the event
     * @param reason     human-readable justification or system context
     * @return the persisted {@link AuditEntry}
     */
    public AuditEntry logEvent(
            String actor,
            String action,
            String sampleCode,
            String oldValue,
            String newValue,
            String reason
    ) {
        AuditEntry entry = new AuditEntry(
                Instant.now(clock),
                actor,
                action,
                sampleCode,
                oldValue,
                newValue,
                reason
        );
        auditRepository.save(entry);
        return entry;
    }

    /**
     * Returns all audit entries for the given sample code in chronological order.
     *
     * @param sampleCode sample identifier
     * @return immutable list of matching audit entries
     */
    public List<AuditEntry> getAuditTrailForSample(String sampleCode) {
        return auditRepository.findBySampleCode(sampleCode);
    }

    /**
     * Returns the full chronological audit trail across all samples.
     *
     * @return immutable list of all audit entries
     */
    public List<AuditEntry> getFullAuditTrail() {
        return auditRepository.findAll();
    }
}
