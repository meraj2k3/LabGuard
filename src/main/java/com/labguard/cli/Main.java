package com.labguard.cli;

import com.labguard.exception.BatchReleaseBlockedException;
import com.labguard.model.AuditEntry;
import com.labguard.model.QcReading;
import com.labguard.model.SampleBatch;
import com.labguard.repository.AuditRepository;
import com.labguard.repository.InMemoryAuditRepository;
import com.labguard.service.AuditService;
import com.labguard.service.BatchReleaseService;
import com.labguard.service.QcRuleEngine;

import java.math.BigDecimal;

/**
 * Console demonstration of LabGuard's OOS rule evaluation, batch release gating,
 * QA override approval, rejection workflow, and immutable audit logging.
 */
public class Main {

    public static void main(String[] args) {
        AuditRepository auditRepository = new InMemoryAuditRepository();
        AuditService auditService = new AuditService(auditRepository);
        QcRuleEngine ruleEngine = new QcRuleEngine();
        BatchReleaseService releaseService = new BatchReleaseService(ruleEngine, auditService);

        System.out.println("=================================================================");
        System.out.println(" LabGuard - Lab OOS & Batch Release Rule Engine + Audit Logger");
        System.out.println("=================================================================\n");

        runPassingBatchWorkflow(releaseService);
        runOosBlockedAndOverrideWorkflow(releaseService);
        runRejectedBatchWorkflow(releaseService);

        printAuditTrail(auditService);
    }

    private static void runPassingBatchWorkflow(BatchReleaseService releaseService) {
        System.out.println("--- Workflow 1: Standard Passing Batch ---");
        SampleBatch batch = new SampleBatch("SMP-2026-001", "BCH-PARA-401", "Paracetamol 500mg Tablet");

        QcReading ph = releaseService.recordReading(
                batch, "pH", "pH",
                new BigDecimal("6.95"), new BigDecimal("6.50"), new BigDecimal("7.50"),
                "A. Sharma"
        );
        QcReading assay = releaseService.recordReading(
                batch, "Assay Purity", "%",
                new BigDecimal("99.40"), new BigDecimal("98.00"), new BigDecimal("102.00"),
                "A. Sharma"
        );
        System.out.printf("Recorded %s = %s %s -> %s%n", ph.testName(), ph.measuredValue(), ph.unit(), ph.specResult());
        System.out.printf("Recorded %s = %s %s -> %s%n", assay.testName(), assay.measuredValue(), assay.unit(), assay.specResult());

        releaseService.submitForQaReview(batch, "A. Sharma");
        releaseService.approveBatch(batch, BatchReleaseService.QA_REVIEWER_ROLE, "All specification criteria met");
        System.out.printf("Final status for %s: %s%n%n", batch.getSampleCode(), batch.getStatus());
    }

    private static void runOosBlockedAndOverrideWorkflow(BatchReleaseService releaseService) {
        System.out.println("--- Workflow 2: OOS Detection, Blocked Release & QA Override ---");
        SampleBatch batch = new SampleBatch("SMP-2026-002", "BCH-AMOX-209", "Amoxicillin Oral Suspension");

        QcReading ph = releaseService.recordReading(
                batch, "pH", "pH",
                new BigDecimal("5.60"), new BigDecimal("5.00"), new BigDecimal("6.50"),
                "P. Nair"
        );
        QcReading assay = releaseService.recordReading(
                batch, "Assay Purity", "%",
                new BigDecimal("94.20"), new BigDecimal("98.00"), new BigDecimal("102.00"),
                "P. Nair"
        );
        System.out.printf("Recorded %s = %s %s -> %s%n", ph.testName(), ph.measuredValue(), ph.unit(), ph.specResult());
        System.out.printf("Recorded %s = %s %s -> %s (Status: %s)%n",
                assay.testName(), assay.measuredValue(), assay.unit(), assay.specResult(), batch.getStatus());

        try {
            System.out.println("Attempting approval without QA override reason...");
            releaseService.approveBatch(batch, BatchReleaseService.QA_REVIEWER_ROLE, "");
        } catch (BatchReleaseBlockedException ex) {
            System.out.println("BLOCKED as expected: " + ex.getMessage());
        }

        System.out.println("Approving with documented QA_REVIEWER override justification...");
        releaseService.approveBatch(
                batch,
                BatchReleaseService.QA_REVIEWER_ROLE,
                "CAPA-2026-14 verified; HPLC recalibration retest confirmed 99.1% purity"
        );
        System.out.printf("Final status for %s: %s%n%n", batch.getSampleCode(), batch.getStatus());
    }

    private static void runRejectedBatchWorkflow(BatchReleaseService releaseService) {
        System.out.println("--- Workflow 3: Batch Rejection ---");
        SampleBatch batch = new SampleBatch("SMP-2026-003", "BCH-SALN-118", "Sterile Saline 0.9%");

        QcReading bioburden = releaseService.recordReading(
                batch, "Bioburden", "CFU/mL",
                new BigDecimal("14.0"), new BigDecimal("0.0"), new BigDecimal("1.0"),
                "R. Verma"
        );
        System.out.printf("Recorded %s = %s %s -> %s%n",
                bioburden.testName(), bioburden.measuredValue(), bioburden.unit(), bioburden.specResult());

        releaseService.rejectBatch(
                batch,
                BatchReleaseService.QA_REVIEWER_ROLE,
                "Confirmed microbial contamination above sterile threshold; batch quarantined"
        );
        System.out.printf("Final status for %s: %s%n%n", batch.getSampleCode(), batch.getStatus());
    }

    private static void printAuditTrail(AuditService auditService) {
        System.out.println("=================================================================");
        System.out.println(" Immutable Audit Trail (" + auditService.getFullAuditTrail().size() + " entries)");
        System.out.println("=================================================================");
        for (AuditEntry entry : auditService.getFullAuditTrail()) {
            System.out.printf("[%s] %-22s | %-12s | %-12s | %s -> %s | %s%n",
                    entry.timestamp(),
                    entry.action(),
                    entry.sampleCode(),
                    entry.actor(),
                    entry.oldValue(),
                    entry.newValue(),
                    entry.reason()
            );
        }
    }
}
