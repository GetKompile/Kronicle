package ai.kompile.kronicle.mcp;

import ai.kompile.kronicle.domain.PersonalBrainService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class KronicleMcpServerTest {

    @Test
    void mcpStdioAndHttpDomainApiWorkTogether(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp);
        final KronicleHttpApiServer[] apiRef = new KronicleHttpApiServer[1];
        KronicleToolRegistry registry = new KronicleToolRegistry(brain, () -> apiRef[0].connectionMetadata());

        assertEquals(21, registry.tools().size());
        assertEquals(6, registry.listResources().size());
        assertEquals(5, registry.listPrompts().size());

        String prevHome = System.getProperty("kronicle.home");
        Path fakeKronicleHome = tmp.resolve("kronicle-home");
        System.setProperty("kronicle.home", fakeKronicleHome.toString());
        try (KronicleHttpApiServer api = new KronicleHttpApiServer(brain, registry.mapper(), "kronicle-test", 0)) {
            apiRef[0] = api;

            // Runtime discovery file written for Obsidian plugin auto-discovery
            Path connFile = fakeKronicleHome.resolve("runtime-connection.json");
            assertTrue(java.nio.file.Files.isRegularFile(connFile));
            JsonNode connMeta = registry.mapper().readTree(connFile.toFile());
            assertEquals(api.baseUrl(), connMeta.path("apiBaseUrl").asText());
            assertEquals("kronicle-test", connMeta.path("runtimeId").asText());

            // Verify MCP initialize + tools/list + tools/call
            JsonNode initReq = registry.mapper().valueToTree(Map.of(
                    "jsonrpc", "2.0", "id", 1, "method", "initialize", "params", Map.of()));
            JsonNode initResp = KronicleMcpServerApplication.handleRpcRequest(registry, initReq);
            assertEquals("kronicle-mcp-server", initResp.path("result").path("serverInfo").path("name").asText());

            JsonNode loadReq = registry.mapper().valueToTree(Map.of(
                    "jsonrpc", "2.0", "id", 2, "method", "tools/call",
                    "params", Map.of("name", "load_starter_notebook", "arguments", Map.of("notebookId", "reading-and-research"))));
            JsonNode loadResp = KronicleMcpServerApplication.handleRpcRequest(registry, loadReq);
            assertFalse(loadResp.path("result").path("isError").asBoolean());

            // Verify loopback HTTP API
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> dashResp = client.send(
                    HttpRequest.newBuilder(URI.create(api.baseUrl() + "/api/kronicle/dashboard"))
                            .header("X-Kronicle-Runtime-Id", "kronicle-test")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, dashResp.statusCode());
            JsonNode dash = registry.mapper().readTree(dashResp.body());
            assertEquals(3, dash.path("totalEntries").asInt());
            assertTrue(dash.path("fts5Enabled").asBoolean());

            // Verify /api/kronicle/search and /api/kronicle/models/status
            HttpResponse<String> searchResp = client.send(
                    HttpRequest.newBuilder(URI.create(api.baseUrl() + "/api/kronicle/search?q=spaced+repetition"))
                            .header("X-Kronicle-Runtime-Id", "kronicle-test")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, searchResp.statusCode());
            assertTrue(registry.mapper().readTree(searchResp.body()).has("citations"));

            HttpResponse<String> modelsResp = client.send(
                    HttpRequest.newBuilder(URI.create(api.baseUrl() + "/api/kronicle/models/status"))
                            .header("X-Kronicle-Runtime-Id", "kronicle-test")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, modelsResp.statusCode());
            assertTrue(registry.mapper().readTree(modelsResp.body()).path("slots").isArray());

            // Verify supersede_entry via HTTP API
            String oldId = brain.listEntries(null, null, null).get(0).id();
            HttpResponse<String> supResp = client.send(
                    HttpRequest.newBuilder(URI.create(api.baseUrl() + "/api/kronicle/entries/supersede"))
                            .header("X-Kronicle-Runtime-Id", "kronicle-test")
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(registry.mapper().writeValueAsString(Map.of(
                                    "oldEntryId", oldId,
                                    "newContent", "Updated decision superseding previous entry.",
                                    "reason", "Revision test"))))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, supResp.statusCode());
            assertEquals("supersedes", registry.mapper().readTree(supResp.body()).path("link").path("relation").asText());

            // Runtime ID mismatch rejected with 409
            HttpResponse<String> badResp = client.send(
                    HttpRequest.newBuilder(URI.create(api.baseUrl() + "/api/kronicle/health"))
                            .header("X-Kronicle-Runtime-Id", "wrong-id")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(409, badResp.statusCode());
        } finally {
            assertFalse(java.nio.file.Files.exists(fakeKronicleHome.resolve("runtime-connection.json")),
                    "Connection discovery file should be removed cleanly on shutdown");
            if (prevHome == null) System.clearProperty("kronicle.home");
            else System.setProperty("kronicle.home", prevHome);
        }
    }
}
