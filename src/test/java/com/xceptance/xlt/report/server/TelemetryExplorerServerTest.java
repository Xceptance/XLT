/*
 * Copyright (c) 2005-2026 Xceptance Software Technologies GmbH
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.xceptance.xlt.report.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.xceptance.xlt.api.engine.ActionData;
import com.xceptance.xlt.api.engine.EventData;
import com.xceptance.xlt.api.engine.RequestData;
import com.xceptance.xlt.api.engine.TransactionData;
import com.xceptance.xlt.report.query.ColumnarQueryEngine;
import com.xceptance.xlt.report.storage.TelemetryIngestionCollector;
import com.xceptance.xlt.report.storage.TelemetryStore;

/**
 * Integration tests for {@link TelemetryExplorerServer}, {@link TelemetryApiServlet}, and {@link TelemetryExplorerMain}.
 */
public class TelemetryExplorerServerTest
{
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private TelemetryStore storage;
    private File resultsDir;
    private File cacheDir;
    private TelemetryExplorerServer server;
    private HttpClient httpClient;

    @Before
    public void setUp() throws Exception
    {
        resultsDir = tempFolder.newFolder("results");
        cacheDir = new File(resultsDir, "telemetry-store");

        // Create a dummy dump file inside resultsDir/ac001/TCheckout/0/output/1000/index.html
        final File dumpDir = new File(resultsDir, "ac001/TCheckout/0/output/1000");
        assertTrue(dumpDir.mkdirs());
        Files.writeString(new File(dumpDir, "index.html").toPath(), "<html><body>Result Browser Dump</body></html>", StandardCharsets.UTF_8);

        final TelemetryIngestionCollector collector = new TelemetryIngestionCollector(cacheDir);

        final TransactionData tx = new TransactionData("TCheckout");
        tx.setTime(1_000_000L);
        tx.setRunTime(500);
        tx.setFailed(true);
        tx.setFailureStackTrace("java.lang.AssertionError: Checkout failed");
        tx.setFailedActionName("PlaceOrder");
        tx.setTestUserNumber("0");
        tx.setDirectoryName("1000");
        tx.setAgentName("ac001");
        tx.setTransactionName("TCheckout");
        collector.collect(tx);

        final ActionData action = new ActionData("PlaceOrder");
        action.setTime(1_000_050L);
        action.setRunTime(400);
        action.setFailed(true);
        action.setAgentName("ac001");
        action.setTransactionName("TCheckout");
        action.setTestUserNumber("0");
        collector.collect(action);

        final RequestData req = new RequestData("PlaceOrder.1");
        req.setTime(1_000_100L);
        req.setRunTime(350);
        req.setFailed(true);
        req.setResponseCode(503);
        req.setBytesSent(250);
        req.setBytesReceived(1200);
        req.setConnectTime(20);
        req.setSendTime(5);
        req.setServerBusyTime(300);
        req.setReceiveTime(25);
        req.setTimeToFirstBytes(325);
        req.setTimeToLastBytes(350);
        req.setUrl("https://shop.example.com/checkout");
        req.setContentType("application/json");
        req.setHttpMethod("POST");
        req.setFormDataEncoding("application/json");
        req.setFormData("{\"cartId\":99}");
        req.setUsedIpAddress("10.0.0.1");
        req.setRequestId("req-checkout-1");
        req.setResponseId("101");
        req.setAgentName("ac001");
        req.setTransactionName("TCheckout");
        req.setTestUserNumber("0");
        collector.collect(req);

        final EventData ev = new EventData("RetryWarning");
        ev.setTime(1_000_200L);
        ev.setTestCaseName("TCheckout");
        ev.setMessage("Retrying checkout backend");
        ev.setAgentName("ac001");
        ev.setTransactionName("TCheckout");
        ev.setTestUserNumber("0");
        collector.collect(ev);

        try (final TelemetryStore built = collector.finish())
        {
            built.saveToDirectory(cacheDir);
        }
        storage = TelemetryStore.loadFromDirectory(cacheDir);

        final ColumnarQueryEngine engine = new ColumnarQueryEngine(storage, resultsDir);
        server = new TelemetryExplorerServer(engine, 0);
        server.start();

        httpClient = HttpClient.newHttpClient();
    }

    @After
    public void tearDown() throws Exception
    {
        if (server != null)
        {
            server.close();
        }
        if (storage != null)
        {
            storage.close();
        }
    }

    @Test
    public void testMetadataEndpoint() throws Exception
    {
        final HttpRequest req = HttpRequest.newBuilder()
                                           .uri(URI.create(server.getBaseUrl() + "/api/v1/metadata"))
                                           .GET()
                                           .build();
        final HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.body().contains("\"TCheckout\""));
        assertTrue(resp.body().contains("\"ac001\""));
        assertTrue(resp.body().contains("\"PlaceOrder.1\""));
    }

    @Test
    public void testTimeSeriesEndpoint() throws Exception
    {
        final String body = """
            {
              "recordType": "R",
              "fromTime": 999000,
              "toTime": 1002000,
              "bucketWidthMs": 1000,
              "groupBy": "NONE"
            }
            """;
        final HttpRequest req = HttpRequest.newBuilder()
                                           .uri(URI.create(server.getBaseUrl() + "/api/v1/timeseries"))
                                           .header("Content-Type", "application/json")
                                           .POST(HttpRequest.BodyPublishers.ofString(body))
                                           .build();
        final HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.body().contains("\"rowsMatched\":1"));
    }

    @Test
    public void testSummaryTableEndpoint() throws Exception
    {
        final String body = """
            {
              "recordType": "R",
              "fromTime": 999000,
              "toTime": 1002000,
              "groupBy": "TIMER"
            }
            """;
        final HttpRequest req = HttpRequest.newBuilder()
                                           .uri(URI.create(server.getBaseUrl() + "/api/v1/summary-table"))
                                           .header("Content-Type", "application/json")
                                           .POST(HttpRequest.BodyPublishers.ofString(body))
                                           .build();
        final HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.body().contains("\"PlaceOrder.1\""));
    }

    @Test
    public void testInspectEndpoint() throws Exception
    {
        final String body = """
            {
              "mode": "FAILED_REQUESTS",
              "fromTime": 999000,
              "toTime": 1002000,
              "limit": 25
            }
            """;
        final HttpRequest req = HttpRequest.newBuilder()
                                           .uri(URI.create(server.getBaseUrl() + "/api/v1/inspect"))
                                           .header("Content-Type", "application/json")
                                           .POST(HttpRequest.BodyPublishers.ofString(body))
                                           .build();
        final HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.body().contains("req-checkout-1"));
        assertTrue(resp.body().contains("https://shop.example.com/checkout"));
    }

    @Test
    public void testSessionEndpoint() throws Exception
    {
        final String body = """
            {
              "agent": "ac001",
              "scenario": "TCheckout",
              "userNumber": "0",
              "targetTime": 1000100,
              "paddingMs": 30000
            }
            """;
        final HttpRequest req = HttpRequest.newBuilder()
                                           .uri(URI.create(server.getBaseUrl() + "/api/v1/session"))
                                           .header("Content-Type", "application/json")
                                           .POST(HttpRequest.BodyPublishers.ofString(body))
                                           .build();
        final HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.body().contains("\"PlaceOrder\""));
        assertTrue(resp.body().contains("\"PlaceOrder.1\""));
        assertTrue(resp.body().contains("\"RetryWarning\""));
        final HttpRequest getSessReq = HttpRequest.newBuilder()
                                                  .uri(URI.create(server.getBaseUrl() + "/api/v1/session?agent=ac001&scenario=TCheckout&userNumber=0&targetTime=1000100"))
                                                  .GET()
                                                  .build();
        final HttpResponse<String> getSessResp = httpClient.send(getSessReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, getSessResp.statusCode());
        assertTrue(getSessResp.body().contains("\"PlaceOrder\""));

        final HttpRequest optReq = HttpRequest.newBuilder()
                                              .uri(URI.create(server.getBaseUrl() + "/api/v1/metadata"))
                                              .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                              .build();
        final HttpResponse<String> optResp = httpClient.send(optReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(204, optResp.statusCode());

        final HttpRequest unkGet = HttpRequest.newBuilder()
                                              .uri(URI.create(server.getBaseUrl() + "/api/v1/unknown"))
                                              .GET()
                                              .build();
        assertEquals(404, httpClient.send(unkGet, HttpResponse.BodyHandlers.ofString()).statusCode());

        final HttpRequest unkPost = HttpRequest.newBuilder()
                                               .uri(URI.create(server.getBaseUrl() + "/api/v1/unknown"))
                                               .POST(HttpRequest.BodyPublishers.ofString("{}"))
                                               .build();
        assertEquals(404, httpClient.send(unkPost, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    public void testStaticUiAndDumpsEndpoints() throws Exception
    {
        final HttpRequest uiReq = HttpRequest.newBuilder()
                                             .uri(URI.create(server.getBaseUrl() + "/"))
                                             .GET()
                                             .build();
        final HttpResponse<String> uiResp = httpClient.send(uiReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, uiResp.statusCode());
        assertTrue(uiResp.body().contains("Telemetry Explorer"));
        assertTrue(uiResp.body().contains("SLOWEST_TRANSACTIONS"));
        assertTrue(uiResp.body().contains("SLOWEST_ACTIONS"));
        assertTrue(uiResp.body().contains("FAILED_ACTIONS"));
        assertTrue(uiResp.body().contains("exportSummaryCsvBtn"));
        assertTrue(uiResp.body().contains("exportForensicCsvBtn"));

        final HttpRequest jsReq = HttpRequest.newBuilder()
                                             .uri(URI.create(server.getBaseUrl() + "/explorer/js/explorer.js"))
                                             .GET()
                                             .build();
        final HttpResponse<String> jsResp = httpClient.send(jsReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, jsResp.statusCode());
        assertTrue(jsResp.body().contains("exportSummaryCsv"));
        assertTrue(jsResp.body().contains("exportForensicCsv"));
        assertTrue(jsResp.body().contains("scheduleChartRender"));
        assertTrue(jsResp.body().contains("wf-target-row"));

        final HttpRequest cssReq = HttpRequest.newBuilder()
                                              .uri(URI.create(server.getBaseUrl() + "/explorer/css/explorer.css"))
                                              .GET()
                                              .build();
        final HttpResponse<String> cssResp = httpClient.send(cssReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, cssResp.statusCode());
        assertTrue(cssResp.body().contains(".wf-target-row"));
        assertTrue(cssResp.body().contains("@media"));

        // Guided Dashboard UI & assets (/guided, /guided.html, guided.css, guided.js)
        final HttpRequest guidedReq = HttpRequest.newBuilder()
                                                 .uri(URI.create(server.getBaseUrl() + "/guided"))
                                                 .GET()
                                                 .build();
        final HttpResponse<String> guidedResp = httpClient.send(guidedReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, guidedResp.statusCode());
        assertTrue(guidedResp.body().contains("Telemetry Explorer"));
        assertTrue(guidedResp.body().contains("Guided Storyboard"));
        assertTrue(guidedResp.body().contains("closedby=\"any\""));

        final HttpRequest guidedJsReq = HttpRequest.newBuilder()
                                                   .uri(URI.create(server.getBaseUrl() + "/explorer/js/guided.js"))
                                                   .GET()
                                                   .build();
        final HttpResponse<String> guidedJsResp = httpClient.send(guidedJsReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, guidedJsResp.statusCode());
        assertTrue(guidedJsResp.body().contains("renderGuidedFindings"));
        assertTrue(guidedJsResp.body().contains("renderAllSignalCharts"));

        final HttpRequest guidedCssReq = HttpRequest.newBuilder()
                                                    .uri(URI.create(server.getBaseUrl() + "/explorer/css/guided.css"))
                                                    .GET()
                                                    .build();
        final HttpResponse<String> guidedCssResp = httpClient.send(guidedCssReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, guidedCssResp.statusCode());
        assertTrue(guidedCssResp.body().contains("@container"));
        assertTrue(guidedCssResp.body().contains("light-dark("));

        final HttpRequest missingAsset = HttpRequest.newBuilder()
                                                    .uri(URI.create(server.getBaseUrl() + "/explorer/missing.js"))
                                                    .GET()
                                                    .build();
        assertEquals(404, httpClient.send(missingAsset, HttpResponse.BodyHandlers.ofString()).statusCode());

        final HttpRequest validReq = HttpRequest.newBuilder()
                                                .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/index.html"))
                                                .GET()
                                                .build();
        final HttpResponse<String> validResp = httpClient.send(validReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, validResp.statusCode());
        assertTrue(validResp.body().contains("Result Browser Dump"));

        final HttpRequest missingReq = HttpRequest.newBuilder()
                                                  .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/9999/index.html"))
                                                  .GET()
                                                  .build();
        final HttpResponse<String> missingResp = httpClient.send(missingReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(404, missingResp.statusCode());

        final HttpRequest forbiddenDumpReq = HttpRequest.newBuilder()
                                                        .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/not-output/index.html"))
                                                        .GET()
                                                        .build();
        assertEquals(403, httpClient.send(forbiddenDumpReq, HttpResponse.BodyHandlers.ofString()).statusCode());

        // Path traversal with .. in DumpResourceServlet
        final HttpRequest traversalDumpReq = HttpRequest.newBuilder()
                                                        .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/../../../../etc/passwd"))
                                                        .GET()
                                                        .build();
        assertTrue("Traversal dump must be rejected with 400 or 403",
                   httpClient.send(traversalDumpReq, HttpResponse.BodyHandlers.ofString()).statusCode() >= 400);

        // Path traversal with URL-encoded %2e%2e in DumpResourceServlet
        final HttpRequest encDumpReq = HttpRequest.newBuilder()
                                                  .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/%2e%2e/%2e%2e/index.html"))
                                                  .GET()
                                                  .build();
        assertTrue("Encoded traversal dump must be rejected with 400 or 403",
                   httpClient.send(encDumpReq, HttpResponse.BodyHandlers.ofString()).statusCode() >= 400);

        // Path traversal in ExplorerStaticServlet
        final HttpRequest traversalStaticReq = HttpRequest.newBuilder()
                                                          .uri(URI.create(server.getBaseUrl() + "/explorer/../../pom.xml"))
                                                          .GET()
                                                          .build();
        assertTrue("Traversal static asset must be rejected with 400 or 403",
                   httpClient.send(traversalStaticReq, HttpResponse.BodyHandlers.ofString()).statusCode() >= 400);

        final HttpRequest encStaticReq = HttpRequest.newBuilder()
                                                    .uri(URI.create(server.getBaseUrl() + "/explorer/%2e%2e/%2e%2e/pom.xml"))
                                                    .GET()
                                                    .build();
        assertTrue("Encoded traversal static asset must be rejected with 400 or 403",
                   httpClient.send(encStaticReq, HttpResponse.BodyHandlers.ofString()).statusCode() >= 400);
    }

    @Test
    public void testDirectCacheMountAndColdIngestionInMain() throws Exception
    {
        assertNotNull(TelemetryExplorerMain.createCommandLineOptions());
        final TelemetryExplorerMain.LoadedDataset loaded =
            TelemetryExplorerMain.loadOrIngestDataset(cacheDir, null, null, true);
        assertNotNull(loaded);
        assertNotNull(loaded.storage());
        assertEquals(resultsDir.getCanonicalFile(), loaded.resultsDir().getCanonicalFile());
        assertEquals("full", loaded.detailMode());
        loaded.storage().close();

        // Also test Case 2: Cold cache ingestion from a results directory with a timers.csv file
        final File coldResultsDir = tempFolder.newFolder("cold-results");
        final File userDir = new File(coldResultsDir, "ac001/TCheckout/0");
        assertTrue(userDir.mkdirs());
        final String csv = "T,TCheckout,1000000,500,false\n"
                         + "A,PlaceOrder,1000050,400,false\n"
                         + "R,PlaceOrder.1,1000100,350,false,250,1200,200,https://shop.example.com/checkout,application/json,20,5,300,25,325,350,req-1,POST,,,5,10.0.0.1,101,10.0.0.1\n";
        Files.writeString(new File(userDir, "timers.csv").toPath(), csv, StandardCharsets.UTF_8);

        final TelemetryExplorerMain.LoadedDataset ingested =
            TelemetryExplorerMain.loadOrIngestDataset(coldResultsDir, null, null, false);
        assertNotNull(ingested);
        assertNotNull(ingested.storage());
        assertEquals(3L, ingested.storage().getTotalRowCount());
        ingested.storage().close();

        // Warm cache mount on the same results directory
        final TelemetryExplorerMain.LoadedDataset warm =
            TelemetryExplorerMain.loadOrIngestDataset(coldResultsDir, null, null, false);
        assertNotNull(warm);
        assertEquals(3L, warm.storage().getTotalRowCount());
        warm.storage().close();

        // Test executeCli: --help, missing args, nonexistent dir, and valid ephemeral start/stop
        assertEquals(0, TelemetryExplorerMain.executeCli(new String[]{"--help"}, false));
        assertEquals(1, TelemetryExplorerMain.executeCli(new String[]{}, false));
        assertEquals(2, TelemetryExplorerMain.executeCli(new String[]{"/nonexistent/path/for/telemetrystore"}, false));
        assertEquals(0, TelemetryExplorerMain.executeCli(
            new String[]{"--port", "0", "--preserve-all-details", "-Dcom.xceptance.xlt.reportgenerator.threads=2", cacheDir.getAbsolutePath()},
            false
        ));
    }

    @Test
    public void testApiEdgeCasesAndContentTypes() throws Exception
    {
        assertEquals("text/html; charset=UTF-8", TelemetryExplorerServer.guessContentType("index.html"));
        assertEquals("application/xhtml+xml; charset=UTF-8", TelemetryExplorerServer.guessContentType("page.xhtml"));
        assertEquals("application/json; charset=UTF-8", TelemetryExplorerServer.guessContentType("network.har"));
        assertEquals("application/xml; charset=UTF-8", TelemetryExplorerServer.guessContentType("data.xml"));
        assertEquals("text/plain; charset=UTF-8", TelemetryExplorerServer.guessContentType("notes.txt"));
        assertEquals("text/plain; charset=UTF-8", TelemetryExplorerServer.guessContentType("output.log"));
        assertEquals("font/woff2", TelemetryExplorerServer.guessContentType("inter.woff2"));
        assertEquals("font/woff", TelemetryExplorerServer.guessContentType("inter.woff"));
        assertEquals("font/ttf", TelemetryExplorerServer.guessContentType("inter.ttf"));
        assertEquals("text/css; charset=UTF-8", TelemetryExplorerServer.guessContentType("style.css"));
        assertEquals("application/javascript; charset=UTF-8", TelemetryExplorerServer.guessContentType("app.js"));
        assertEquals("image/png", TelemetryExplorerServer.guessContentType("logo.png"));
        assertEquals("application/octet-stream", TelemetryExplorerServer.guessContentType("archive.bin"));
        assertEquals("application/octet-stream", TelemetryExplorerServer.guessContentType("noext"));

        // Combined single-pass POST /api/v1/dashboard endpoint
        final String dashBody = """
            {
              "recordType": "R",
              "fromTime": 999000,
              "toTime": 1002000,
              "bucketWidthMs": 1000,
              "chartGroupBy": "USED_IP",
              "summaryGroupBy": "TIMER"
            }
            """;
        final HttpRequest dashReq = HttpRequest.newBuilder()
                                               .uri(URI.create(server.getBaseUrl() + "/api/v1/dashboard"))
                                               .header("Content-Type", "application/json")
                                               .POST(HttpRequest.BodyPublishers.ofString(dashBody))
                                               .build();
        final HttpResponse<String> dashResp = httpClient.send(dashReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, dashResp.statusCode());
        assertTrue(dashResp.body().contains("\"timeSeries\""));
        assertTrue(dashResp.body().contains("\"summaryTable\""));
        assertTrue(dashResp.body().contains("\"PlaceOrder.1\""));

        // Empty body POST on /api/v1/timeseries should deserialize default {} spec and return 200
        final HttpRequest emptyPost = HttpRequest.newBuilder()
                                                 .uri(URI.create(server.getBaseUrl() + "/api/v1/timeseries"))
                                                 .POST(HttpRequest.BodyPublishers.noBody())
                                                 .build();
        assertEquals(200, httpClient.send(emptyPost, HttpResponse.BodyHandlers.ofString()).statusCode());

        // Invalid JSON body POST should return 400
        final HttpRequest badJsonPost = HttpRequest.newBuilder()
                                                   .uri(URI.create(server.getBaseUrl() + "/api/v1/timeseries"))
                                                   .POST(HttpRequest.BodyPublishers.ofString("{invalid-json"))
                                                   .build();
        assertEquals(400, httpClient.send(badJsonPost, HttpResponse.BodyHandlers.ofString()).statusCode());

        // GET /api/v1/session with non-numeric targetTime should fall back cleanly
        final HttpRequest badLongGet = HttpRequest.newBuilder()
                                                  .uri(URI.create(server.getBaseUrl() + "/api/v1/session?agent=ac001&testCase=TCheckout&user=0&time=notanumber"))
                                                  .GET()
                                                  .build();
        assertEquals(200, httpClient.send(badLongGet, HttpResponse.BodyHandlers.ofString()).statusCode());

        // Server with null resultsDir returns 404 on /dumps/*
        final ColumnarQueryEngine noDumpsEngine = new ColumnarQueryEngine(storage, null);
        try (final TelemetryExplorerServer noDumpsServer = new TelemetryExplorerServer(noDumpsEngine, "localhost", 0))
        {
            noDumpsServer.start();
            assertEquals(noDumpsEngine, noDumpsServer.getQueryEngine());
            assertTrue(noDumpsServer.getBaseUrl().startsWith("http://localhost:"));
            final HttpRequest dumpReq = HttpRequest.newBuilder()
                                                   .uri(URI.create(noDumpsServer.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/index.html"))
                                                   .GET()
                                                   .build();
            assertEquals(404, httpClient.send(dumpReq, HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test
    public void testLoopbackCorsAllowlistAndPayloadCapC7() throws Exception
    {
        // 1. Unit assertions on loopback Origin validation
        assertTrue(TelemetryApiServlet.isLoopbackOrigin("http://127.0.0.1:8484"));
        assertTrue(TelemetryApiServlet.isLoopbackOrigin("http://localhost:3000"));
        assertTrue(TelemetryApiServlet.isLoopbackOrigin("https://[::1]:8484"));
        assertFalse(TelemetryApiServlet.isLoopbackOrigin("https://evil.example.com"));
        assertFalse(TelemetryApiServlet.isLoopbackOrigin("http://127.0.0.1.evil.example.com"));
        assertFalse(TelemetryApiServlet.isLoopbackOrigin("null"));
        assertFalse(TelemetryApiServlet.isLoopbackOrigin("file:///tmp/index.html"));

        // 2. Live HTTP requests with Origin header over raw TCP socket (since java.net.http.HttpClient restricts Origin)
        final String allowedResp = sendRawHttp(
            "GET /api/v1/metadata HTTP/1.1\r\n"
            + "Host: 127.0.0.1:" + server.getPort() + "\r\n"
            + "Origin: http://127.0.0.1:" + server.getPort() + "\r\n"
            + "Connection: close\r\n\r\n"
        );
        assertTrue(allowedResp.startsWith("HTTP/1.1 200"));
        assertTrue(allowedResp.contains("Access-Control-Allow-Origin: http://127.0.0.1:" + server.getPort()));
        assertTrue(allowedResp.contains("Vary: Origin"));

        final String evilGetResp = sendRawHttp(
            "GET /api/v1/metadata HTTP/1.1\r\n"
            + "Host: 127.0.0.1:" + server.getPort() + "\r\n"
            + "Origin: https://evil.example.com\r\n"
            + "Connection: close\r\n\r\n"
        );
        assertTrue(evilGetResp.startsWith("HTTP/1.1 403"));
        assertFalse(evilGetResp.contains("Access-Control-Allow-Origin"));

        final String evilOptionsResp = sendRawHttp(
            "OPTIONS /api/v1/inspect HTTP/1.1\r\n"
            + "Host: 127.0.0.1:" + server.getPort() + "\r\n"
            + "Origin: https://evil.example.com\r\n"
            + "Connection: close\r\n\r\n"
        );
        assertTrue(evilOptionsResp.startsWith("HTTP/1.1 403"));
        assertFalse(evilOptionsResp.contains("Access-Control-Allow-Origin"));

        final String evilPostResp = sendRawHttp(
            "POST /api/v1/inspect HTTP/1.1\r\n"
            + "Host: 127.0.0.1:" + server.getPort() + "\r\n"
            + "Origin: https://evil.example.com\r\n"
            + "Content-Type: application/json\r\n"
            + "Content-Length: 2\r\n"
            + "Connection: close\r\n\r\n"
            + "{}"
        );
        assertTrue(evilPostResp.startsWith("HTTP/1.1 403"));
        assertFalse(evilPostResp.contains("Access-Control-Allow-Origin"));

        // 3. Oversized JSON request body (> 1 MiB) must be rejected with 413 Payload Too Large
        final byte[] oversizedJson = new byte[TelemetryApiServlet.MAX_JSON_BODY_BYTES + 128];
        java.util.Arrays.fill(oversizedJson, (byte) ' ');
        oversizedJson[0] = '{';
        oversizedJson[oversizedJson.length - 1] = '}';
        final HttpRequest oversizedReq = HttpRequest.newBuilder()
                                                    .uri(URI.create(server.getBaseUrl() + "/api/v1/timeseries"))
                                                    .header("Content-Type", "application/json")
                                                    .POST(HttpRequest.BodyPublishers.ofByteArray(oversizedJson))
                                                    .build();
        final HttpResponse<String> oversizedResp = httpClient.send(oversizedReq, HttpResponse.BodyHandlers.ofString());
        assertEquals(413, oversizedResp.statusCode());
        assertTrue(oversizedResp.body().contains("exceeds maximum allowed size"));
    }

    @Test
    public void testDumpServletSecurityHeadersAndSymlinkContainment() throws Exception
    {
        // 1. Existing index.html viewer shell: must include nosniff + sandbox allow-scripts
        final HttpResponse<String> viewerResp = httpClient.send(
            HttpRequest.newBuilder()
                       .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/index.html"))
                       .GET()
                       .build(),
            HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, viewerResp.statusCode());
        assertEquals("nosniff", viewerResp.headers().firstValue("X-Content-Type-Options").orElse(null));
        assertEquals("sandbox allow-scripts", viewerResp.headers().firstValue("Content-Security-Policy").orElse(null));

        // 2. Captured dump content under pages/, responses/, cache/: strict sandbox without allow-scripts
        final Path dumpRoot = resultsDir.toPath().resolve("ac001/TCheckout/0/output/1000");
        Files.createDirectories(dumpRoot.resolve("pages"));
        Files.createDirectories(dumpRoot.resolve("responses"));
        Files.createDirectories(dumpRoot.resolve("cache"));
        Files.writeString(dumpRoot.resolve("pages/0001.html"), "<script>alert(1)</script>", StandardCharsets.UTF_8);
        Files.writeString(dumpRoot.resolve("responses/0001.json"), "{\"ok\":true}", StandardCharsets.UTF_8);
        Files.writeString(dumpRoot.resolve("cache/c1.html"), "<b>cached</b>", StandardCharsets.UTF_8);

        for (final String sub : new String[] { "pages/0001.html", "responses/0001.json", "cache/c1.html" })
        {
            final HttpResponse<String> subResp = httpClient.send(
                HttpRequest.newBuilder()
                           .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/" + sub))
                           .GET()
                           .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, subResp.statusCode());
            assertEquals("nosniff", subResp.headers().firstValue("X-Content-Type-Options").orElse(null));
            assertEquals("sandbox", subResp.headers().firstValue("Content-Security-Policy").orElse(null));
        }

        // 3. Symlink escaping resultsDir must be rejected with 403
        final File outsideFile = tempFolder.newFile("outside-secret.html");
        Files.writeString(outsideFile.toPath(), "TOP_SECRET", StandardCharsets.UTF_8);
        Files.createSymbolicLink(dumpRoot.resolve("escape.html"), outsideFile.toPath());

        final HttpResponse<String> symlinkResp = httpClient.send(
            HttpRequest.newBuilder()
                       .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/escape.html"))
                       .GET()
                       .build(),
            HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, symlinkResp.statusCode());
        assertFalse(symlinkResp.body().contains("TOP_SECRET"));

        // Dangling symlink pointing outside resultsDir must also return 403 rather than leaking existence
        final Path danglingTarget = outsideFile.toPath().resolveSibling("nonexistent-secret.html");
        Files.createSymbolicLink(dumpRoot.resolve("dangling.html"), danglingTarget);
        final HttpResponse<String> danglingResp = httpClient.send(
            HttpRequest.newBuilder()
                       .uri(URI.create(server.getBaseUrl() + "/dumps/ac001/TCheckout/0/output/1000/dangling.html"))
                       .GET()
                       .build(),
            HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, danglingResp.statusCode());
    }

    @Test
    public void testDashboardOverallPercentilesAndBoundedFailedTransactionsInspect() throws Exception
    {
        final File customResults = tempFolder.newFolder("bimodal-results");
        final File customCache = new File(customResults, "telemetry-store");
        final Path dump1000 = customResults.toPath().resolve("ac001/TCheckout/0/output/1000");
        Files.createDirectories(dump1000);
        Files.writeString(dump1000.resolve("index.html"), "<html>dump</html>", StandardCharsets.UTF_8);

        final TelemetryIngestionCollector collector = new TelemetryIngestionCollector(customCache);
        // 90 FastReq at 10ms, 10 SlowReq at 1000ms -> true overall p95 is ~1000ms (weighted average would be ~109ms)
        for (int i = 0; i < 100; i++)
        {
            final boolean isSlow = i >= 90;
            final RequestData req = new RequestData(isSlow ? "SlowReq" : "FastReq");
            req.setTime(1_000_000L + i * 10L);
            req.setRunTime(isSlow ? 1000 : 10);
            req.setFailed(false);
            req.setResponseCode(200);
            req.setAgentName("ac001");
            req.setTransactionName("TCheckout");
            req.setTestUserNumber("0");
            req.setHttpMethod("GET");
            req.setContentType("text/html");
            req.setUrl("https://shop.example.com/" + (isSlow ? "slow" : "fast"));
            collector.collect(req);
        }

        // 25 failed transactions with runtimes 100..2500; limit=5 must return top 5 slowest and keep totalMatching=25
        for (int i = 1; i <= 25; i++)
        {
            final TransactionData tx = new TransactionData("TCheckout");
            tx.setTime(1_001_000L + i * 10L);
            tx.setRunTime(i * 100);
            tx.setFailed(true);
            tx.setFailedActionName("Step" + i);
            tx.setFailureStackTrace("AssertionError #" + i);
            tx.setAgentName("ac001");
            tx.setTransactionName("TCheckout");
            tx.setTestUserNumber("0");
            tx.setDirectoryName(i == 25 ? "1000" : "9999");
            collector.collect(tx);
        }

        try (final TelemetryStore built = collector.finish())
        {
            built.saveToDirectory(customCache);
        }

        final ObjectMapper mapper = new ObjectMapper();
        try (final TelemetryStore bimodalStore = TelemetryStore.loadFromDirectory(customCache);
             final TelemetryExplorerServer customServer =
                 new TelemetryExplorerServer(new ColumnarQueryEngine(bimodalStore, customResults), 0))
        {
            customServer.start();

            // 1. Verify dashboard summaryTable.overall exact percentile
            final String dashBody = """
                {
                  "recordType": "R",
                  "fromTime": 999000,
                  "toTime": 1002000,
                  "bucketWidthMs": 1000,
                  "chartGroupBy": "NONE",
                  "summaryGroupBy": "TIMER"
                }
                """;
            final HttpResponse<String> dashResp = httpClient.send(
                HttpRequest.newBuilder()
                           .uri(URI.create(customServer.getBaseUrl() + "/api/v1/dashboard"))
                           .header("Content-Type", "application/json")
                           .POST(HttpRequest.BodyPublishers.ofString(dashBody))
                           .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, dashResp.statusCode());
            final JsonNode dashJson = mapper.readTree(dashResp.body());
            final JsonNode summaryTable = dashJson.get("summaryTable");
            assertNotNull(summaryTable);
            final JsonNode overall = summaryTable.get("overall");
            assertNotNull("summaryTable.overall must be present", overall);
            assertFalse("summaryTable.overall must not be null", overall.isNull());
            assertEquals(100L, overall.get("count").asLong());
            final double overallP95 = overall.get("p95").asDouble();
            assertTrue("True overall p95 across 90@10ms + 10@1000ms must be >= 990ms, got " + overallP95,
                       overallP95 >= 990.0);

            // 2. Verify guided.js consumes bottomData.overall
            final HttpResponse<String> jsResp = httpClient.send(
                HttpRequest.newBuilder()
                           .uri(URI.create(customServer.getBaseUrl() + "/explorer/js/guided.js"))
                           .GET()
                           .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, jsResp.statusCode());
            assertTrue("guided.js must read bottomData.overall", jsResp.body().contains("bottomData.overall"));

            // 3. Verify FAILED_TRANSACTIONS top-K bounded response + deferred dumpUrl resolution
            final String inspBody = """
                {
                  "mode": "FAILED_TRANSACTIONS",
                  "fromTime": 999000,
                  "toTime": 1002000,
                  "limit": 5
                }
                """;
            final HttpResponse<String> inspResp = httpClient.send(
                HttpRequest.newBuilder()
                           .uri(URI.create(customServer.getBaseUrl() + "/api/v1/inspect"))
                           .header("Content-Type", "application/json")
                           .POST(HttpRequest.BodyPublishers.ofString(inspBody))
                           .build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, inspResp.statusCode());
            final JsonNode inspJson = mapper.readTree(inspResp.body());
            assertEquals(25, inspJson.get("totalMatchingCount").asInt());
            final JsonNode recs = inspJson.get("records");
            assertEquals(5, recs.size());
            assertEquals(2500, recs.get(0).get("runTime").asInt());
            assertEquals("/dumps/ac001/TCheckout/0/output/1000/index.html", recs.get(0).get("dumpUrl").asText());
            assertEquals(2400, recs.get(1).get("runTime").asInt());
            assertTrue(recs.get(1).get("dumpUrl").isNull());
            assertEquals(2100, recs.get(4).get("runTime").asInt());
        }
    }

    private String sendRawHttp(final String rawRequest) throws Exception
    {
        try (final Socket socket = new Socket("127.0.0.1", server.getPort());
             final OutputStream out = socket.getOutputStream();
             final InputStream in = socket.getInputStream())
        {
            out.write(rawRequest.getBytes(StandardCharsets.UTF_8));
            out.flush();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
