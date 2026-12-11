package com.labguard.repository;

import com.labguard.model.AuditEntry;

import java.util.List;

/**
 * Persistence contract for immutable audit trail entries.
 * Enables swapping the default in-memory store with a JDBC/MySQL implementation
 * without modifying business logic in the service layer.
 */
public interface AuditRepository {

    /**
     * Persists a single immutable audit entry.
     *
     * @param entry the audit entry to store
     */
    void save(AuditEntry entry);

    /**
     * Retrieves all audit entries associated with a specific sample code
     * in chronological order.
     *
     * @param sampleCode the unique sample identifier
     * @return immutable list of matching audit entries
     */
    List<AuditEntry> findBySampleCode(String sampleCode);

    /**
     * Retrieves the complete audit log across all samples in chronological order.
     *
     * @return immutable list of all audit entries
     */
    List<AuditEntry> findAll();
}
