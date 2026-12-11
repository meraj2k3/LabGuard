package com.labguard.service;

import com.labguard.exception.BatchReleaseBlockedException;
import com.labguard.model.AuditEntry;
import com.labguard.model.BatchStatus;
import com.labguard.model.QcReading;
import com.labguard.model.SampleBatch;
import com.labguard.model.SpecResult;
import com.labguard.repository.AuditRepository;
import com.labguard.repository.InMemoryAuditRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatchReleaseServiceTest {

    private AuditRepository auditRepository;
    private AuditService auditService;
    private BatchReleaseService releaseService;

    @BeforeEach
    void setUp() {
        auditRepository = new InMemoryAuditRepository();
        auditService = new AuditService(auditRepository);
        QcRuleEngine ruleEngine = new QcRuleEngine();
        releaseService = new BatchReleaseService(ruleEngine, auditService);
    }

    @Test
    @DisplayName("Approving a batch with no QC readings throws BatchReleaseBlockedException and logs RELEASE_BLOCKED")
    void approvingBatchWithNoReadingsIsBlocked() {
        SampleBatch batch = new SampleBatch("SMP-EMPTY-01", "BCH-001", "Purified Water");

        assertThrows(BatchReleaseBlockedException.class, () ->
                releaseService.approveBatch(batch, BatchReleaseService.QA_REVIEWER_ROLE, "Trying early approval")
        );

        assertEquals(BatchStatus.RECEIVED, batch.getStatus());

        List<AuditEntry> logs = auditService.getAuditTrailForSample("SMP-EMPTY-01");
        assertEquals(1, logs.size());
        assertEquals(AuditService.ACTION_RELEASE_BLOCKED, logs.get(0).action());
        assertEquals("RECEIVED", logs.get(0).oldValue());
        assertEquals("APPROVED", logs.get(0).newValue());
        assertEquals(BatchReleaseService.QA_REVIEWER_ROLE, logs.get(0).actor());
    }

    @Test
    @DisplayName("Approving a batch with an OOS reading and no override reason throws BatchReleaseBlockedException and logs RELEASE_BLOCKED")
    void approvingOosBatchWithoutOverrideReasonIsBlockedAndLogged() {
        SampleBatch batch = new SampleBatch("SMP-OOS-01", "BCH-002", "Amoxicillin Suspension");

        QcReading oosReading = releaseService.recordReading(
                batch,
                "Assay Purity",
                "%",
                new BigDecimal("94.20"),
                new BigDecimal("98.00"),
                new BigDecimal("102.00"),
                "P. Nair"
        );
        assertEquals(SpecResult.OOS, oosReading.specResult());
        assertEquals(BatchStatus.PENDING_QA_REVIEW, batch.getStatus());

        assertThrows(BatchReleaseBlockedException.class, () ->
                releaseService.approveBatch(batch, BatchReleaseService.QA_REVIEWER_ROLE, "   ")
        );

        assertEquals(BatchStatus.PENDING_QA_REVIEW, batch.getStatus());

        List<AuditEntry> logs = auditService.getAuditTrailForSample("SMP-OOS-01");
        AuditEntry lastEntry = logs.get(logs.size() - 1);
        assertEquals(AuditService.ACTION_RELEASE_BLOCKED, lastEntry.action());
        assertEquals("PENDING_QA_REVIEW", lastEntry.oldValue());
        assertEquals("APPROVED", lastEntry.newValue());
        assertEquals(BatchReleaseService.QA_REVIEWER_ROLE, lastEntry.actor());
        assertTrue(lastEntry.reason().contains("OOS"));
    }

    @Test
    @DisplayName("Approving an OOS batch by a non-QA actor is blocked even when a reason is provided")
    void approvingOosBatchByNonQaActorIsBlocked() {
        SampleBatch batch = new SampleBatch("SMP-OOS-ROLE", "BCH-003", "Ibuprofen 200mg");
        releaseService.recordReading(
                batch, "pH", "pH",
                new BigDecimal("4.10"), new BigDecimal("5.00"), new BigDecimal("7.00"),
                "LAB_ANALYST"
        );

        assertThrows(BatchReleaseBlockedException.class, () ->
                releaseService.approveBatch(batch, "LAB_ANALYST", "Analyst attempting unauthorized override")
        );

        assertEquals(BatchStatus.PENDING_QA_REVIEW, batch.getStatus());
        List<AuditEntry> logs = auditService.getAuditTrailForSample("SMP-OOS-ROLE");
        assertEquals(AuditService.ACTION_RELEASE_BLOCKED, logs.get(logs.size() - 1).action());
    }

    @Test
    @DisplayName("Approving a batch with an OOS reading + valid QA_REVIEWER override succeeds and logs QA_OVERRIDE_APPROVED")
    void approvingOosBatchWithValidQaOverrideSucceedsAndLogsOverride() {
        SampleBatch batch = new SampleBatch("SMP-OOS-02", "BCH-004", "Amoxicillin Suspension");
        releaseService.recordReading(
                batch,
                "Assay Purity",
                "%",
                new BigDecimal("95.00"),
                new BigDecimal("98.00"),
                new BigDecimal("102.00"),
                "P. Nair"
        );

        String overrideReason = "CAPA-2026-88: Instrument drift verified; retest confirmed 99.3%";
        releaseService.approveBatch(batch, BatchReleaseService.QA_REVIEWER_ROLE, overrideReason);

        assertEquals(BatchStatus.APPROVED, batch.getStatus());

        List<AuditEntry> logs = auditService.getAuditTrailForSample("SMP-OOS-02");
        List<String> actions = logs.stream().map(AuditEntry::action).toList();
        assertEquals(
                List.of(
                        AuditService.ACTION_READING_RECORDED,
                        AuditService.ACTION_OOS_DETECTED,
                        AuditService.ACTION_STATUS_CHANGED,
                        AuditService.ACTION_STATUS_CHANGED,
                        AuditService.ACTION_QA_OVERRIDE_APPROVED,
                        AuditService.ACTION_STATUS_CHANGED
                ),
                actions
        );

        AuditEntry overrideEntry = logs.get(4);
        assertEquals(AuditService.ACTION_QA_OVERRIDE_APPROVED, overrideEntry.action());
        assertEquals(BatchReleaseService.QA_REVIEWER_ROLE, overrideEntry.actor());
        assertEquals("PENDING_QA_REVIEW", overrideEntry.oldValue());
        assertEquals("APPROVED", overrideEntry.newValue());
        assertEquals(overrideReason, overrideEntry.reason());
    }

    @Test
    @DisplayName("Audit log entries are recorded in exact chronological order with accurate oldValue, newValue, actor, and reason")
    void auditEntriesRecordedInOrderWithAccurateFields() {
        SampleBatch batch = new SampleBatch("SMP-PASS-01", "BCH-005", "Paracetamol 500mg Tablet");

        releaseService.recordReading(
                batch, "pH", "pH",
                new BigDecimal("7.00"), new BigDecimal("6.50"), new BigDecimal("7.50"),
                "A. Sharma"
        );
        releaseService.submitForQaReview(batch, "A. Sharma");
        releaseService.approveBatch(batch, "QA_REVIEWER", "Batch meets USP monograph");

        assertEquals(BatchStatus.APPROVED, batch.getStatus());

        List<AuditEntry> logs = auditRepository.findBySampleCode("SMP-PASS-01");
        assertEquals(4, logs.size());

        // 1. READING_RECORDED
        assertEquals(AuditService.ACTION_READING_RECORDED, logs.get(0).action());
        assertEquals("A. Sharma", logs.get(0).actor());
        assertEquals("NONE", logs.get(0).oldValue());
        assertEquals("pH = 7.00 pH [PASS]", logs.get(0).newValue());
        assertEquals("Spec [6.50, 7.50] pH", logs.get(0).reason());

        // 2. RECEIVED -> IN_TESTING
        assertEquals(AuditService.ACTION_STATUS_CHANGED, logs.get(1).action());
        assertEquals("A. Sharma", logs.get(1).actor());
        assertEquals("RECEIVED", logs.get(1).oldValue());
        assertEquals("IN_TESTING", logs.get(1).newValue());
        assertEquals("First QC reading recorded", logs.get(1).reason());

        // 3. IN_TESTING -> PENDING_QA_REVIEW
        assertEquals(AuditService.ACTION_STATUS_CHANGED, logs.get(2).action());
        assertEquals("A. Sharma", logs.get(2).actor());
        assertEquals("IN_TESTING", logs.get(2).oldValue());
        assertEquals("PENDING_QA_REVIEW", logs.get(2).newValue());
        assertEquals("Submitted for QA review", logs.get(2).reason());

        // 4. PENDING_QA_REVIEW -> APPROVED
        assertEquals(AuditService.ACTION_STATUS_CHANGED, logs.get(3).action());
        assertEquals("QA_REVIEWER", logs.get(3).actor());
        assertEquals("PENDING_QA_REVIEW", logs.get(3).oldValue());
        assertEquals("APPROVED", logs.get(3).newValue());
        assertEquals("Batch meets USP monograph", logs.get(3).reason());
    }

    @Test
    @DisplayName("Rejecting a batch requires a non-blank reason and logs STATUS_CHANGED to REJECTED")
    void rejectingBatchRequiresNonBlankReason() {
        SampleBatch batch = new SampleBatch("SMP-REJ-01", "BCH-006", "Sterile Saline 0.9%");
        releaseService.recordReading(
                batch, "Bioburden", "CFU/mL",
                new BigDecimal("12.0"), new BigDecimal("0.0"), new BigDecimal("1.0"),
                "R. Verma"
        );

        assertThrows(BatchReleaseBlockedException.class, () ->
                releaseService.rejectBatch(batch, "QA_REVIEWER", "")
        );
        assertEquals(BatchStatus.PENDING_QA_REVIEW, batch.getStatus());

        releaseService.rejectBatch(batch, "QA_REVIEWER", "Microbial limit failure confirmed");
        assertEquals(BatchStatus.REJECTED, batch.getStatus());

        List<AuditEntry> logs = auditService.getAuditTrailForSample("SMP-REJ-01");
        AuditEntry finalEntry = logs.get(logs.size() - 1);
        assertEquals(AuditService.ACTION_STATUS_CHANGED, finalEntry.action());
        assertEquals("PENDING_QA_REVIEW", finalEntry.oldValue());
        assertEquals("REJECTED", finalEntry.newValue());
        assertEquals("Microbial limit failure confirmed", finalEntry.reason());
    }
}
