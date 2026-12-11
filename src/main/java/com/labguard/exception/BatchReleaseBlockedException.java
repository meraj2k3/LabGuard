package com.labguard.exception;

/**
 * Thrown when a batch release or status transition violates laboratory
 * quality assurance rules (e.g., approving a batch with no readings or
 * with unresolved Out-of-Spec readings without QA reviewer override).
 */
public class BatchReleaseBlockedException extends RuntimeException {

    public BatchReleaseBlockedException(String message) {
        super(message);
    }
}
