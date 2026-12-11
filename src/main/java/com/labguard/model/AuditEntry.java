package com.labguard.model;

import com.labguard.exception.InvalidSpecException;

import java.time.Instant;

/**
 * Immutable audit trail record capturing every significant laboratory event
 * for regulatory traceability (e.g., 21 CFR Part 11 style attribution).
 */
public record AuditEntry(
        Instant timestamp,
        String actor,
        String action,
        String sampleCode,
        String oldValue,
        String newValue,
        String reason
) {
    public AuditEntry {
        if (timestamp == null) {
            throw new InvalidSpecException("Audit timestamp must not be null.");
        }
        if (actor == null || actor.isBlank()) {
            throw new InvalidSpecException("Audit actor must not be blank.");
        }
        if (action == null || action.isBlank()) {
            throw new InvalidSpecException("Audit action must not be blank.");
        }
        if (sampleCode == null || sampleCode.isBlank()) {
            throw new InvalidSpecException("Audit sampleCode must not be blank.");
        }

        actor = actor.trim();
        action = action.trim();
        sampleCode = sampleCode.trim();
        oldValue = oldValue == null ? "" : oldValue.trim();
        newValue = newValue == null ? "" : newValue.trim();
        reason = reason == null ? "" : reason.trim();
    }
}
