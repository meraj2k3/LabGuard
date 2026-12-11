# LabGuard — Lab OOS & Batch Release Rule Engine + Audit Logger

**LabGuard** is a lightweight, full-stack Java LIMS (Laboratory Information Management System) module designed for pharmaceutical and life-science quality control workflows. It automates **Out-of-Spec (OOS)** detection, enforces **QA batch release gating**, and records an **immutable, chronological audit trail** aligned with regulated laboratory traceability practices.

Built with **Java 26**, **Maven**, **JUnit 5**, **Gson**, Java's embedded `HttpServer`, and a zero-dependency responsive single-page web UI—no Spring Boot or external database setup required to run or test.

---

## Architecture & Layer Summary

The codebase uses clean layered separation and **constructor injection** (no hidden static/global mutable state):

```text
com.labguard
├── model/          Domain models & enums (BatchStatus, SpecResult, QcReading, SampleBatch, AuditEntry)
├── exception/      Domain exceptions (InvalidSpecException, BatchReleaseBlockedException)
├── repository/     Persistence contract (AuditRepository) + thread-safe InMemoryAuditRepository
├── service/        Core business logic (QcRuleEngine, AuditService, BatchReleaseService)
├── web/            Embedded HttpServer + Gson ISO-8601 TypeAdapter (LabGuardWebServer)
└── cli/            Console workflow demonstration (Main)

src/main/resources/web/index.html   Responsive single-page LIMS dashboard (HTML/CSS/vanilla JS)
sql/schema.sql                      Production-ready MySQL 8+ relational schema
src/test/java/com/labguard/...      JUnit 5 unit & HTTP integration tests
```

### Core Business Rules
1. **Input Validation (`QcRuleEngine`):** Rejects null readings, blank test names/units/analysts, missing numeric bounds, or inverted ranges (`minSpec > maxSpec`) by throwing `InvalidSpecException`.
2. **Inclusive OOS Evaluation (`QcRuleEngine`):** Uses `BigDecimal` precision; `minSpec <= measuredValue <= maxSpec` evaluates to `PASS`, otherwise `OOS`.
3. **Controlled Batch Release (`BatchReleaseService`):**
   - Automatically transitions `RECEIVED -> IN_TESTING` on the first QC reading and escalates to `PENDING_QA_REVIEW` whenever an `OOS` reading is recorded.
   - Blocks `APPROVED` (`BatchReleaseBlockedException` + `RELEASE_BLOCKED` audit log) if no QC readings exist, if any reading is `OOS` without a non-blank override reason, or if a non-`QA_REVIEWER` actor attempts an OOS override.
   - Allows `APPROVED` with an `OOS` reading **only** when a `QA_REVIEWER` supplies a non-blank `qaOverrideReason`, explicitly logging `QA_OVERRIDE_APPROVED`.
   - Allows `REJECTED` only when a mandatory non-blank rejection reason is supplied.
4. **Immutable Audit Trail (`AuditService`):** Automatically persists timestamped `AuditEntry` records for `READING_RECORDED`, `OOS_DETECTED`, `STATUS_CHANGED`, `RELEASE_BLOCKED`, and `QA_OVERRIDE_APPROVED`.

---

## Quick Start (Maven Commands)

### Prerequisites
- **JDK 26** (`java -version` -> `26.0.1`)
- **Apache Maven 3.9+**

### 1. Run Unit & Integration Tests
```bash
mvn test
```

### 2. Run the Web UI & Embedded REST Server
```bash
mvn compile exec:java -Dexec.mainClass="com.labguard.web.LabGuardWebServer"
```
Then open **[http://localhost:8080](http://localhost:8080)** in your browser.  
*(Optional: set the `PORT` environment variable to bind a different port.)*

### 3. Run the CLI Demo
```bash
mvn compile exec:java -Dexec.mainClass="com.labguard.cli.Main"
```

---

## REST API Endpoints

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/` | Serves the single-page LIMS UI (`index.html`). |
| `GET` | `/api/state` | Returns all sample batches (with QC readings) and the full chronological audit trail. |
| `POST` | `/api/readings` | Evaluates a new QC reading (`PASS`/`OOS`), updates batch state, logs audit events (`400` on invalid input, `409` if batch is finalized). |
| `POST` | `/api/release` | Executes `APPROVE` or `REJECT` with QA gating rules (`409` with JSON error + updated audit log if blocked). |

---

## Relational Database Readiness (`sql/schema.sql`)

While `InMemoryAuditRepository` allows zero-setup local execution and fast tests, `AuditRepository` decouples business logic from storage so a JDBC/MySQL repository can be swapped in without changing any service code.

[`sql/schema.sql`](sql/schema.sql) defines production-ready MySQL tables matching the Java domain models:
- `samples` — primary key, unique `sample_code`, `ENUM` lifecycle status, batch/status indexes.
- `qc_readings` — foreign key to `samples(id)`, `DECIMAL(14, 4)` numeric precision, `CHECK (min_spec <= max_spec)`, `PASS`/`OOS` enum.
- `audit_logs` — foreign key to `samples(sample_code)` with `ON DELETE RESTRICT` to protect audit immutability, indexed by `(sample_code, event_timestamp)` and `action`.

---

## Review & Verification Notes (AI-Assisted Development)

All generated code was systematically reviewed and verified for correctness and maintainability:
- **Precision & Boundary Safety:** Verified `BigDecimal.compareTo` inclusive bounds (`measuredValue == minSpec` and `measuredValue == maxSpec` return `PASS`; strictly outside returns `OOS`) via unit tests.
- **JDK 26 Serialization:** Implemented an explicit Gson `TypeAdapter<Instant>` to serialize timestamps as ISO-8601 UTC strings without reflective access into `java.time` internals.
- **Concurrency & Immutability:** Used Java `record` types (`QcReading`, `AuditEntry`), `CopyOnWriteArrayList` in `InMemoryAuditRepository`, and per-batch synchronization in `BatchReleaseService`.
- **Automated & Live Verification:** Verified compilation on JDK 26 (`maven-compiler-plugin` 3.14.0), full `mvn test` execution (unit + embedded HTTP endpoint tests), and live startup of `LabGuardWebServer` on `http://localhost:8080`.
