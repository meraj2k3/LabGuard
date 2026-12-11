package com.labguard.web;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import com.labguard.exception.BatchReleaseBlockedException;
import com.labguard.exception.InvalidSpecException;
import com.labguard.model.AuditEntry;
import com.labguard.model.QcReading;
import com.labguard.model.SampleBatch;
import com.labguard.repository.AuditRepository;
import com.labguard.repository.InMemoryAuditRepository;
import com.labguard.service.AuditService;
import com.labguard.service.BatchReleaseService;
import com.labguard.service.QcRuleEngine;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;

/**
 * Lightweight embedded HTTP server exposing the LabGuard single-page UI
 * and JSON REST endpoints without external framework boilerplate.
 */
public class LabGuardWebServer {

    private static final int DEFAULT_PORT = 8080;
    private static final String INDEX_RESOURCE_PATH = "/web/index.html";

    private final int port;
    private final BatchReleaseService batchReleaseService;
    private final AuditService auditService;
    private final Map<String, SampleBatch> batches;
    private final Gson gson;
    private HttpServer server;

    public LabGuardWebServer(
            int port,
            BatchReleaseService batchReleaseService,
            AuditService auditService,
            Map<String, SampleBatch> batches
    ) {
        this.port = port;
        this.batchReleaseService = Objects.requireNonNull(batchReleaseService, "BatchReleaseService must not be null.");
        this.auditService = Objects.requireNonNull(auditService, "AuditService must not be null.");
        this.batches = Collections.synchronizedMap(new LinkedHashMap<>(Objects.requireNonNull(batches)));
        this.gson = createGson();
    }

    /**
     * Entry point for starting the embedded LabGuard web server.
     * Port defaults to 8080 and can be overridden via the {@code PORT} environment variable.
     */
    public static void main(String[] args) throws IOException {
        int port = resolvePort();
        LabGuardWebServer webServer = createDemoServer(port);
        webServer.start();
        System.out.println("LabGuard web server started at http://localhost:" + webServer.getPort());
        System.out.println("Press Ctrl+C to stop.");
    }

    /**
     * Creates a server instance wired with in-memory storage and pre-seeded
     * with two realistic pharmaceutical QC demo batches.
     *
     * @param port TCP port to bind (0 selects an ephemeral port)
     * @return configured {@link LabGuardWebServer} ready to start
     */
    public static LabGuardWebServer createDemoServer(int port) {
        AuditRepository auditRepository = new InMemoryAuditRepository();
        AuditService auditService = new AuditService(auditRepository);
        QcRuleEngine qcRuleEngine = new QcRuleEngine();
        BatchReleaseService batchReleaseService = new BatchReleaseService(qcRuleEngine, auditService);

        Map<String, SampleBatch> demoBatches = seedDemoBatches(batchReleaseService);
        return new LabGuardWebServer(port, batchReleaseService, auditService, demoBatches);
    }

    /**
     * Starts listening for incoming HTTP requests.
     */
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", this::handleIndex);
        server.createContext("/api/state", this::handleGetState);
        server.createContext("/api/readings", this::handlePostReading);
        server.createContext("/api/release", this::handlePostRelease);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
    }

    /**
     * Gracefully stops the embedded HTTP server.
     */
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    /**
     * Returns the bound TCP port (useful when started on ephemeral port 0).
     */
    public int getPort() {
        return server != null ? server.getAddress().getPort() : port;
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJsonError(exchange, 405, "Method not allowed. Use GET.");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            sendJsonError(exchange, 404, "Endpoint not found: " + path);
            return;
        }

        byte[] htmlBytes = loadIndexHtml();
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.sendResponseHeaders(200, htmlBytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(htmlBytes);
        }
    }

    private void handleGetState(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJsonError(exchange, 405, "Method not allowed. Use GET.");
            return;
        }
        sendJson(exchange, 200, buildStateResponse(null, null));
    }

    private void handlePostReading(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJsonError(exchange, 405, "Method not allowed. Use POST.");
            return;
        }

        try {
            String body = readRequestBody(exchange);
            ReadingRequest request = gson.fromJson(body, ReadingRequest.class);
            if (request == null) {
                sendJsonError(exchange, 400, "Request body must be valid JSON.");
                return;
            }
            if (request.sampleCode == null || request.sampleCode.isBlank()) {
                sendJsonError(exchange, 400, "Field 'sampleCode' is required.");
                return;
            }

            SampleBatch batch = findBatch(request.sampleCode);
            if (batch == null) {
                sendJsonError(exchange, 400, "Unknown sample batch: " + request.sampleCode);
                return;
            }

            QcReading reading = batchReleaseService.recordReading(
                    batch,
                    request.testName,
                    request.unit,
                    request.measuredValue,
                    request.minSpec,
                    request.maxSpec,
                    request.analystName
            );

            String message = reading.specResult().name() + ": Recorded " + reading.testName()
                    + " (" + reading.measuredValue().toPlainString() + " " + reading.unit()
                    + ") for " + batch.getSampleCode() + ".";
            sendJson(exchange, 200, buildStateResponse(message, reading));
        } catch (JsonParseException | NumberFormatException ex) {
            sendJsonError(exchange, 400, "Malformed JSON or invalid numeric value: " + ex.getMessage());
        } catch (InvalidSpecException ex) {
            sendJsonError(exchange, 400, ex.getMessage());
        } catch (BatchReleaseBlockedException ex) {
            sendJson(exchange, 409, buildErrorWithStateResponse(ex.getMessage()));
        } catch (Exception ex) {
            sendJsonError(exchange, 500, "Unexpected server error: " + ex.getMessage());
        }
    }

    private void handlePostRelease(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJsonError(exchange, 405, "Method not allowed. Use POST.");
            return;
        }

        try {
            String body = readRequestBody(exchange);
            ReleaseRequest request = gson.fromJson(body, ReleaseRequest.class);
            if (request == null) {
                sendJsonError(exchange, 400, "Request body must be valid JSON.");
                return;
            }
            if (request.sampleCode == null || request.sampleCode.isBlank()) {
                sendJsonError(exchange, 400, "Field 'sampleCode' is required.");
                return;
            }
            if (request.action == null || request.action.isBlank()) {
                sendJsonError(exchange, 400, "Field 'action' is required ('APPROVE' or 'REJECT').");
                return;
            }

            SampleBatch batch = findBatch(request.sampleCode);
            if (batch == null) {
                sendJsonError(exchange, 400, "Unknown sample batch: " + request.sampleCode);
                return;
            }

            String actor = (request.actor == null || request.actor.isBlank())
                    ? BatchReleaseService.QA_REVIEWER_ROLE
                    : request.actor.trim();
            String normalizedAction = request.action.trim().toUpperCase(Locale.ROOT);

            String message;
            switch (normalizedAction) {
                case "APPROVE" -> {
                    batchReleaseService.approveBatch(batch, actor, request.reason);
                    message = "Batch " + batch.getSampleCode() + " has been APPROVED by " + actor + ".";
                }
                case "REJECT" -> {
                    batchReleaseService.rejectBatch(batch, actor, request.reason);
                    message = "Batch " + batch.getSampleCode() + " has been REJECTED by " + actor + ".";
                }
                default -> {
                    sendJsonError(exchange, 400, "Unsupported action '" + request.action + "'. Expected APPROVE or REJECT.");
                    return;
                }
            }

            sendJson(exchange, 200, buildStateResponse(message, null));
        } catch (JsonParseException ex) {
            sendJsonError(exchange, 400, "Malformed JSON payload: " + ex.getMessage());
        } catch (InvalidSpecException ex) {
            sendJsonError(exchange, 400, ex.getMessage());
        } catch (BatchReleaseBlockedException ex) {
            sendJson(exchange, 409, buildErrorWithStateResponse(ex.getMessage()));
        } catch (Exception ex) {
            sendJsonError(exchange, 500, "Unexpected server error: " + ex.getMessage());
        }
    }

    private SampleBatch findBatch(String sampleCode) {
        return batches.get(sampleCode.trim());
    }

    private StateResponse buildStateResponse(String message, QcReading latestReading) {
        List<BatchView> batchViews;
        synchronized (batches) {
            Collection<SampleBatch> snapshot = batches.values();
            batchViews = snapshot.stream().map(BatchView::from).toList();
        }
        List<AuditEntry> auditLogs = auditService.getFullAuditTrail();
        return new StateResponse(message, null, latestReading, batchViews, auditLogs);
    }

    private StateResponse buildErrorWithStateResponse(String errorMessage) {
        List<BatchView> batchViews;
        synchronized (batches) {
            batchViews = batches.values().stream().map(BatchView::from).toList();
        }
        List<AuditEntry> auditLogs = auditService.getFullAuditTrail();
        return new StateResponse(null, errorMessage, null, batchViews, auditLogs);
    }

    private void sendJsonError(HttpExchange exchange, int statusCode, String message) throws IOException {
        sendJson(exchange, statusCode, Map.of("error", message));
    }

    private void sendJson(HttpExchange exchange, int statusCode, Object payload) throws IOException {
        byte[] jsonBytes = gson.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(statusCode, jsonBytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(jsonBytes);
        }
    }

    private String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private byte[] loadIndexHtml() throws IOException {
        try (InputStream in = LabGuardWebServer.class.getResourceAsStream(INDEX_RESOURCE_PATH)) {
            if (in == null) {
                throw new IOException("UI resource not found on classpath: " + INDEX_RESOURCE_PATH);
            }
            return in.readAllBytes();
        }
    }

    private static int resolvePort() {
        String envPort = System.getenv("PORT");
        if (envPort == null || envPort.isBlank()) {
            return DEFAULT_PORT;
        }
        try {
            return Integer.parseInt(envPort.trim());
        } catch (NumberFormatException ex) {
            System.err.println("Invalid PORT env value '" + envPort + "', falling back to " + DEFAULT_PORT);
            return DEFAULT_PORT;
        }
    }

    private static Map<String, SampleBatch> seedDemoBatches(BatchReleaseService releaseService) {
        Map<String, SampleBatch> seeded = new LinkedHashMap<>();

        // Demo Batch 1: All QC readings in specification (ready for QA release)
        SampleBatch passingBatch = new SampleBatch(
                "SMP-2026-001",
                "BCH-PARA-401",
                "Paracetamol 500mg Tablet"
        );
        releaseService.recordReading(
                passingBatch, "pH", "pH",
                new BigDecimal("6.95"), new BigDecimal("6.50"), new BigDecimal("7.50"),
                "A. Sharma"
        );
        releaseService.recordReading(
                passingBatch, "Assay Purity", "%",
                new BigDecimal("99.40"), new BigDecimal("98.00"), new BigDecimal("102.00"),
                "A. Sharma"
        );
        releaseService.recordReading(
                passingBatch, "Moisture Content", "%",
                new BigDecimal("1.85"), new BigDecimal("0.00"), new BigDecimal("3.00"),
                "R. Verma"
        );
        releaseService.submitForQaReview(passingBatch, "A. Sharma");
        seeded.put(passingBatch.getSampleCode(), passingBatch);

        // Demo Batch 2: Contains an Out-of-Spec reading (escalated to PENDING_QA_REVIEW)
        SampleBatch oosBatch = new SampleBatch(
                "SMP-2026-002",
                "BCH-AMOX-209",
                "Amoxicillin Oral Suspension"
        );
        releaseService.recordReading(
                oosBatch, "pH", "pH",
                new BigDecimal("5.60"), new BigDecimal("5.00"), new BigDecimal("6.50"),
                "P. Nair"
        );
        releaseService.recordReading(
                oosBatch, "Assay Purity", "%",
                new BigDecimal("94.20"), new BigDecimal("98.00"), new BigDecimal("102.00"),
                "P. Nair"
        );
        seeded.put(oosBatch.getSampleCode(), oosBatch);

        return seeded;
    }

    /**
     * Configures Gson with an explicit ISO-8601 {@link Instant} {@link TypeAdapter}
     * to guarantee clean JSON timestamps and full JDK 26 compatibility.
     */
    public static Gson createGson() {
        return new GsonBuilder()
                .registerTypeAdapter(Instant.class, new InstantTypeAdapter())
                .setPrettyPrinting()
                .create();
    }

    private static final class InstantTypeAdapter extends TypeAdapter<Instant> {
        @Override
        public void write(JsonWriter out, Instant value) throws IOException {
            if (value == null) {
                out.nullValue();
            } else {
                out.value(value.toString());
            }
        }

        @Override
        public Instant read(JsonReader in) throws IOException {
            if (in.peek() == JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            return Instant.parse(in.nextString());
        }
    }

    private static final class ReadingRequest {
        String sampleCode;
        String testName;
        String unit;
        BigDecimal measuredValue;
        BigDecimal minSpec;
        BigDecimal maxSpec;
        String analystName;
    }

    private static final class ReleaseRequest {
        String sampleCode;
        String action;
        String actor;
        String reason;
    }

    private record BatchView(
            String sampleCode,
            String batchNumber,
            String sampleType,
            String status,
            boolean hasOosReading,
            long oosCount,
            List<QcReading> readings
    ) {
        static BatchView from(SampleBatch batch) {
            return new BatchView(
                    batch.getSampleCode(),
                    batch.getBatchNumber(),
                    batch.getSampleType(),
                    batch.getStatus().name(),
                    batch.hasOosReading(),
                    batch.getOosCount(),
                    batch.getReadings()
            );
        }
    }

    private record StateResponse(
            String message,
            String error,
            QcReading reading,
            List<BatchView> batches,
            List<AuditEntry> auditLogs
    ) {
    }
}
