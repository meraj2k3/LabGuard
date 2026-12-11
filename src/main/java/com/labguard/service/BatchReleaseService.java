package com.labguard.service;

import com.labguard.exception.BatchReleaseBlockedException;
import com.labguard.exception.InvalidSpecException;
import com.labguard.model.BatchStatus;
import com.labguard.model.QcReading;
import com.labguard.model.SampleBatch;
import com.labguard.model.SpecResult;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/**
 * Orchestrates QC reading evaluation, automatic Out-of-Spec (OOS) flagging,
 * controlled batch status transitions, and QA release gating with full audit logging.
 */
public class BatchReleaseService {

    public static final String QA_REVIEWER_ROLE = "QA_REVIEWER";

    private final QcRuleEngine qcRuleEngine;
    private final AuditService auditService;

    public BatchReleaseService(QcRuleEngine qcRuleEngine, AuditService auditService) {
        this.qcRuleEngine = Objects.requireNonNull(qcRuleEngine, "QcRuleEngine must not be null.");
        this.auditService = Objects.requireNonNull(auditService, "AuditService must not be null.");
    }

    /**
     * Evaluates a new QC reading against its specification limits, attaches it to the batch,
     * logs audit events, and advances the batch status when appropriate.
     *
     * <p>Business rules:
     * <ul>
     *   <li>Rejects null batches or invalid specification values via {@link InvalidSpecException}.</li>
     *   <li>Blocks adding readings to already finalized ({@code APPROVED} or {@code REJECTED}) batches.</li>
     *   <li>Logs {@code READING_RECORDED}; if {@code OOS}, also logs {@code OOS_DETECTED}.</li>
     *   <li>Transitions {@code RECEIVED -> IN_TESTING} on first reading, and automatically escalates
     *       to {@code PENDING_QA_REVIEW} whenever an {@code OOS} reading is detected.</li>
     * </ul>
     *
     * @param batch         target sample batch
     * @param testName      analytical test name
     * @param unit          unit of measurement
     * @param measuredValue observed measurement
     * @param minSpec       inclusive lower specification bound
     * @param maxSpec       inclusive upper specification bound
     * @param analystName   analyst recording the measurement
     * @return the newly created and evaluated {@link QcReading}
     */
    public QcReading recordReading(
            SampleBatch batch,
            String testName,
            String unit,
            BigDecimal measuredValue,
            BigDecimal minSpec,
            BigDecimal maxSpec,
            String analystName
    ) {
        requireNonNullBatch(batch);

        synchronized (batch) {
            if (batch.isFinalized()) {
                throw new BatchReleaseBlockedException(
                        "Cannot record new QC readings for finalized batch " + batch.getSampleCode()
                                + " (status: " + batch.getStatus() + ")."
                );
            }

            QcReading reading = qcRuleEngine.evaluateAndCreateReading(
                    testName, unit, measuredValue, minSpec, maxSpec, analystName
            );
            batch.addReading(reading);

            String formattedReading = reading.testName() + " = "
                    + reading.measuredValue().toPlainString() + " " + reading.unit()
                    + " [" + reading.specResult() + "]";
            String specRange = "Spec [" + reading.minSpec().toPlainString()
                    + ", " + reading.maxSpec().toPlainString() + "] " + reading.unit();

            auditService.logEvent(
                    reading.analystName(),
                    AuditService.ACTION_READING_RECORDED,
                    batch.getSampleCode(),
                    "NONE",
                    formattedReading,
                    specRange
            );

            if (reading.specResult() == SpecResult.OOS) {
                auditService.logEvent(
                        reading.analystName(),
                        AuditService.ACTION_OOS_DETECTED,
                        batch.getSampleCode(),
                        specRange,
                        reading.measuredValue().toPlainString() + " " + reading.unit() + " [OOS]",
                        reading.testName() + " exceeded acceptable specification bounds"
                );
            }

            if (batch.getStatus() == BatchStatus.RECEIVED) {
                transitionStatus(
                        batch,
                        BatchStatus.IN_TESTING,
                        reading.analystName(),
                        "First QC reading recorded"
                );
            }

            if (reading.specResult() == SpecResult.OOS && batch.getStatus() != BatchStatus.PENDING_QA_REVIEW) {
                transitionStatus(
                        batch,
                        BatchStatus.PENDING_QA_REVIEW,
                        reading.analystName(),
                        "OOS reading detected on " + reading.testName() + "; escalated for QA review"
                );
            }

            return reading;
        }
    }

    /**
     * Moves a batch from {@code IN_TESTING} to {@code PENDING_QA_REVIEW} when testing is complete.
     *
     * @param batch target sample batch
     * @param actor user initiating QA submission
     */
    public void submitForQaReview(SampleBatch batch, String actor) {
        requireNonNullBatch(batch);
        String validActor = requireNonBlankActor(actor);

        synchronized (batch) {
            if (batch.isFinalized()) {
                throw new BatchReleaseBlockedException(
                        "Cannot submit finalized batch " + batch.getSampleCode() + " for QA review."
                );
            }
            if (!batch.hasReadings()) {
                throw new BatchReleaseBlockedException(
                        "Cannot submit batch " + batch.getSampleCode() + " for QA review without QC readings."
                );
            }
            if (batch.getStatus() != BatchStatus.PENDING_QA_REVIEW) {
                transitionStatus(batch, BatchStatus.PENDING_QA_REVIEW, validActor, "Submitted for QA review");
            }
        }
    }

    /**
     * Attempts to approve a sample batch for release.
     *
     * <p>Business rules:
     * <ul>
     *   <li>Blocks approval ({@link BatchReleaseBlockedException} + {@code RELEASE_BLOCKED} audit log)
     *       if the batch has no QC readings recorded.</li>
     *   <li>Blocks approval if any reading is {@code OOS} and no non-blank {@code qaOverrideReason} is provided.</li>
     *   <li>Allows approval with an {@code OOS} reading ONLY when {@code actor} is a {@code QA_REVIEWER}
     *       and provides a non-blank {@code qaOverrideReason}, explicitly logging {@code QA_OVERRIDE_APPROVED}.</li>
     * </ul>
     *
     * @param batch            target sample batch
     * @param actor            approving user or role (must be {@code QA_REVIEWER} for OOS overrides)
     * @param qaOverrideReason optional note for passing batches; mandatory override justification for OOS batches
     */
    public void approveBatch(SampleBatch batch, String actor, String qaOverrideReason) {
        requireNonNullBatch(batch);
        String validActor = requireNonBlankActor(actor);

        synchronized (batch) {
            BatchStatus currentStatus = batch.getStatus();

            if (batch.isFinalized()) {
                String message = "Batch " + batch.getSampleCode()
                        + " is already finalized as " + currentStatus + ".";
                auditService.logEvent(
                        validActor,
                        AuditService.ACTION_RELEASE_BLOCKED,
                        batch.getSampleCode(),
                        currentStatus.name(),
                        BatchStatus.APPROVED.name(),
                        message
                );
                throw new BatchReleaseBlockedException(message);
            }

            if (!batch.hasReadings()) {
                String message = "Cannot approve batch " + batch.getSampleCode()
                        + ": no QC readings have been recorded.";
                auditService.logEvent(
                        validActor,
                        AuditService.ACTION_RELEASE_BLOCKED,
                        batch.getSampleCode(),
                        currentStatus.name(),
                        BatchStatus.APPROVED.name(),
                        "Blocked approval: no QC readings recorded"
                );
                throw new BatchReleaseBlockedException(message);
            }

            if (batch.hasOosReading()) {
                if (qaOverrideReason == null || qaOverrideReason.isBlank()) {
                    String message = "Cannot approve batch " + batch.getSampleCode()
                            + ": " + batch.getOosCount()
                            + " OOS reading(s) detected. Provide a QA override reason from a QA_REVIEWER.";
                    auditService.logEvent(
                            validActor,
                            AuditService.ACTION_RELEASE_BLOCKED,
                            batch.getSampleCode(),
                            currentStatus.name(),
                            BatchStatus.APPROVED.name(),
                            "Blocked approval: OOS reading present without QA override reason"
                    );
                    throw new BatchReleaseBlockedException(message);
                }

                if (!isQaReviewer(validActor)) {
                    String message = "Cannot approve batch " + batch.getSampleCode()
                            + " with OOS reading(s): QA_REVIEWER role is required to authorize an override.";
                    auditService.logEvent(
                            validActor,
                            AuditService.ACTION_RELEASE_BLOCKED,
                            batch.getSampleCode(),
                            currentStatus.name(),
                            BatchStatus.APPROVED.name(),
                            "Blocked OOS override: actor '" + validActor + "' is not a QA_REVIEWER"
                    );
                    throw new BatchReleaseBlockedException(message);
                }

                String trimmedReason = qaOverrideReason.trim();
                auditService.logEvent(
                        validActor,
                        AuditService.ACTION_QA_OVERRIDE_APPROVED,
                        batch.getSampleCode(),
                        currentStatus.name(),
                        BatchStatus.APPROVED.name(),
                        trimmedReason
                );
                transitionStatus(
                        batch,
                        BatchStatus.APPROVED,
                        validActor,
                        "Approved via QA override: " + trimmedReason
                );
                return;
            }

            String approvalNote = (qaOverrideReason != null && !qaOverrideReason.isBlank())
                    ? qaOverrideReason.trim()
                    : "All QC readings passed specification";
            transitionStatus(batch, BatchStatus.APPROVED, validActor, approvalNote);
        }
    }

    /**
     * Rejects a sample batch with a mandatory non-blank rejection reason.
     *
     * @param batch           target sample batch
     * @param actor           user or role rejecting the batch
     * @param rejectionReason mandatory justification for rejection
     */
    public void rejectBatch(SampleBatch batch, String actor, String rejectionReason) {
        requireNonNullBatch(batch);
        String validActor = requireNonBlankActor(actor);

        synchronized (batch) {
            BatchStatus currentStatus = batch.getStatus();

            if (batch.isFinalized()) {
                String message = "Batch " + batch.getSampleCode()
                        + " is already finalized as " + currentStatus + ".";
                auditService.logEvent(
                        validActor,
                        AuditService.ACTION_RELEASE_BLOCKED,
                        batch.getSampleCode(),
                        currentStatus.name(),
                        BatchStatus.REJECTED.name(),
                        message
                );
                throw new BatchReleaseBlockedException(message);
            }

            if (rejectionReason == null || rejectionReason.isBlank()) {
                String message = "Cannot reject batch " + batch.getSampleCode()
                        + ": a non-blank rejection reason is required.";
                auditService.logEvent(
                        validActor,
                        AuditService.ACTION_RELEASE_BLOCKED,
                        batch.getSampleCode(),
                        currentStatus.name(),
                        BatchStatus.REJECTED.name(),
                        "Blocked rejection: missing mandatory rejection reason"
                );
                throw new BatchReleaseBlockedException(message);
            }

            transitionStatus(batch, BatchStatus.REJECTED, validActor, rejectionReason.trim());
        }
    }

    private void transitionStatus(SampleBatch batch, BatchStatus targetStatus, String actor, String reason) {
        BatchStatus previousStatus = batch.getStatus();
        batch.setStatus(targetStatus);
        auditService.logEvent(
                actor,
                AuditService.ACTION_STATUS_CHANGED,
                batch.getSampleCode(),
                previousStatus.name(),
                targetStatus.name(),
                reason
        );
    }

    private boolean isQaReviewer(String actor) {
        String upper = actor.trim().toUpperCase(Locale.ROOT);
        return upper.equals(QA_REVIEWER_ROLE)
                || upper.startsWith(QA_REVIEWER_ROLE + " ")
                || upper.startsWith(QA_REVIEWER_ROLE + ":")
                || upper.startsWith(QA_REVIEWER_ROLE + "-");
    }

    private void requireNonNullBatch(SampleBatch batch) {
        if (batch == null) {
            throw new InvalidSpecException("Sample batch must not be null.");
        }
    }

    private String requireNonBlankActor(String actor) {
        if (actor == null || actor.isBlank()) {
            throw new InvalidSpecException("Actor must not be blank.");
        }
        return actor.trim();
    }
}
