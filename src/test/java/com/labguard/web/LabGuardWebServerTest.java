package com.labguard.web;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LabGuardWebServerTest {

    private LabGuardWebServer server;
    private HttpClient httpClient;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = LabGuardWebServer.createDemoServer(0);
        server.start();
        httpClient = HttpClient.newHttpClient();
        baseUrl = "http://localhost:" + server.getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    @DisplayName("GET / serves single-page HTML UI and GET /api/state returns pre-seeded batches and ISO-8601 audit logs")
    void servesIndexAndInitialState() throws Exception {
        HttpResponse<String> htmlResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, htmlResp.statusCode());
        assertTrue(htmlResp.body().contains("LabGuard"));

        HttpResponse<String> stateResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/state")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, stateResp.statusCode());

        JsonObject json = JsonParser.parseString(stateResp.body()).getAsJsonObject();
        assertEquals(2, json.getAsJsonArray("batches").size());
        assertTrue(json.getAsJsonArray("auditLogs").size() >= 2);
        String firstTimestamp = json.getAsJsonArray("auditLogs")
                .get(0).getAsJsonObject()
                .get("timestamp").getAsString();
        assertTrue(firstTimestamp.endsWith("Z"), "Expected ISO-8601 UTC timestamp string, got: " + firstTimestamp);
    }

    @Test
    @DisplayName("POST /api/readings returns 400 on invalid spec range and 200 on valid reading")
    void handlesReadingSubmissionAndValidation() throws Exception {
        String invalidPayload = """
                {
                  "sampleCode": "SMP-2026-001",
                  "testName": "Viscosity",
                  "unit": "cP",
                  "measuredValue": 12.0,
                  "minSpec": 20.0,
                  "maxSpec": 10.0,
                  "analystName": "A. Sharma"
                }
                """;
        HttpResponse<String> badResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/readings"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(invalidPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(400, badResp.statusCode());
        assertTrue(badResp.body().contains("error"));

        String validPayload = """
                {
                  "sampleCode": "SMP-2026-001",
                  "testName": "Dissolution",
                  "unit": "%",
                  "measuredValue": 92.5,
                  "minSpec": 80.0,
                  "maxSpec": 100.0,
                  "analystName": "A. Sharma"
                }
                """;
        HttpResponse<String> okResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/readings"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(validPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, okResp.statusCode());
        JsonObject okJson = JsonParser.parseString(okResp.body()).getAsJsonObject();
        assertEquals("PASS", okJson.getAsJsonObject("reading").get("specResult").getAsString());
    }

    @Test
    @DisplayName("POST /api/release returns 409 when approving OOS batch without override reason, then 200 with QA override")
    void blocksThenApprovesOosBatchViaHttp() throws Exception {
        String blockedPayload = """
                {
                  "sampleCode": "SMP-2026-002",
                  "action": "APPROVE",
                  "actor": "QA_REVIEWER",
                  "reason": ""
                }
                """;
        HttpResponse<String> blockedResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/release"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(blockedPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(409, blockedResp.statusCode());
        assertTrue(blockedResp.body().contains("OOS"));

        String overridePayload = """
                {
                  "sampleCode": "SMP-2026-002",
                  "action": "APPROVE",
                  "actor": "QA_REVIEWER",
                  "reason": "CAPA-2026-14 verified retest within specification"
                }
                """;
        HttpResponse<String> approvedResp = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/release"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(overridePayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, approvedResp.statusCode());
        assertTrue(approvedResp.body().contains("APPROVED"));
    }
}
