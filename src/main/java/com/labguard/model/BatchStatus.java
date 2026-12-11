package com.labguard.model;

/**
 * Lifecycle states of a laboratory sample batch.
 */
public enum BatchStatus {
    RECEIVED,
    IN_TESTING,
    PENDING_QA_REVIEW,
    APPROVED,
    REJECTED
}
