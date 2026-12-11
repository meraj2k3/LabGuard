package com.labguard.repository;

import com.labguard.exception.InvalidSpecException;
import com.labguard.model.AuditEntry;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory implementation of {@link AuditRepository}.
 * Suitable for local execution, demos, and fast unit testing with zero external database setup.
 */
public class InMemoryAuditRepository implements AuditRepository {

    private final List<AuditEntry> entries = new CopyOnWriteArrayList<>();

    @Override
    public void save(AuditEntry entry) {
        if (entry == null) {
            throw new InvalidSpecException("Audit entry must not be null.");
        }
        entries.add(entry);
    }

    @Override
    public List<AuditEntry> findBySampleCode(String sampleCode) {
        if (sampleCode == null || sampleCode.isBlank()) {
            return List.of();
        }
        String normalizedCode = sampleCode.trim();
        return entries.stream()
                .filter(entry -> entry.sampleCode().equals(normalizedCode))
                .toList();
    }

    @Override
    public List<AuditEntry> findAll() {
        return List.copyOf(entries);
    }
}
