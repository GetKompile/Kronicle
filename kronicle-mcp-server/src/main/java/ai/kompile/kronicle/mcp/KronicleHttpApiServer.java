package ai.kompile.kronicle.mcp;

import ai.kompile.kronicle.domain.ObsidianBrainBridge;
import ai.kompile.kronicle.domain.PersonalBrainService;
import ai.kompile.kronicle.domain.PersonalIntegrationCatalog;
import ai.kompile.kronicle.domain.SpinProfileCatalog;
import ai.kompile.kronicle.domain.StarterNotebooks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Localhost-only HTTP domain API serving declarative routes declared in product-chat-policy.json
 * for the zero-Angular Kronicle web Personal Brain panels and desktop Obsidian plugin.
 */
public final class KronicleHttpApiServer implements AutoCloseable {
    private final PersonalBrainService brain;
    private final ObjectMapper mapper;
    private final String runtimeId;
    private final HttpServer server;
    private final Path connectionFile;

    public KronicleHttpApiServer(PersonalBrainService brain, ObjectMapper mapper, String runtimeId, int port) throws IOException {
        this.brain = brain;
        this.mapper = mapper;
        this.runtimeId = runtimeId;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        this.server.setExecutor(Executors.newFixedThreadPool(4));
        this.server.createContext("/api/kronicle/", this::handleRequest);
        this.server.start();
        this.connectionFile = resolveConnectionFile();
        writeConnectionDiscoveryFile();
    }

    private static Path resolveConnectionFile() {
        String prop = System.getProperty("kronicle.home");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop.trim()).toAbsolutePath().normalize().resolve("runtime-connection.json");
        }
        String env = System.getenv("KRONICLE_HOME");
        if (env != null && !env.isBlank()) {
            return Path.of(env.trim()).toAbsolutePath().normalize().resolve("runtime-connection.json");
        }
        return Path.of(System.getProperty("user.home", ".")).resolve(".kronicle").resolve("runtime-connection.json");
    }

    private void writeConnectionDiscoveryFile() {
        try {
            Files.createDirectories(connectionFile.getParent());
            Map<String, Object> meta = new LinkedHashMap<>(connectionMetadata());
            meta.put("pid", ProcessHandle.current().pid());
            Path tmp = connectionFile.resolveSibling(connectionFile.getFileName() + ".tmp." + ProcessHandle.current().pid());
            Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(meta) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, connectionFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
            // Non-fatal: HTTP API remains functional even if discovery file cannot be written.
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port();
    }

    public Map<String, Object> connectionMetadata() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("schema", "kronicle.connection.v1");
        meta.put("status", "READY");
        meta.put("runtimeId", runtimeId);
        meta.put("apiBaseUrl", baseUrl());
        meta.put("workspaceRoot", brain.workspaceRoot().toString());
        return meta;
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String headerRuntimeId = exchange.getRequestHeaders().getFirst("X-Kronicle-Runtime-Id");
            if (headerRuntimeId != null && !headerRuntimeId.isBlank() && !headerRuntimeId.equals(runtimeId)) {
                sendJson(exchange, 409, Map.of("error", "Runtime ID mismatch"));
                return;
            }

            if ("GET".equals(method) && "/api/kronicle/health".equals(path)) {
                sendJson(exchange, 200, Map.of("status", "ok", "runtimeId", runtimeId));
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/dashboard".equals(path)) {
                sendJson(exchange, 200, brain.buildDashboard());
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/entries".equals(path)) {
                sendJson(exchange, 200, Map.of("entries", brain.listEntries(null, null, null)));
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/entries/capture".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                List<String> tags = readTags(body.get("tags"));
                var entry = brain.captureNote(
                        body.path("title").asText(null),
                        body.path("content").asText(""),
                        body.path("kind").asText("note"),
                        body.path("status").asText("inbox"),
                        body.path("trustLevel").asText(null),
                        tags,
                        body.path("sourceRef").asText("web-panel"));
                sendJson(exchange, 200, entry);
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/entries/supersede".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                var result = brain.supersedeEntry(
                        body.path("oldEntryId").asText(""),
                        body.path("replacementEntryId").asText(null),
                        body.path("newTitle").asText(null),
                        body.path("newContent").asText(null),
                        body.path("reason").asText(null));
                sendJson(exchange, 200, result);
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/daily".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                var entry = brain.appendDailyLog(
                        body.path("bullet").asText(""),
                        body.path("date").asText(null),
                        readTags(body.get("tags")));
                sendJson(exchange, 200, entry);
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/timeline".equals(path)) {
                sendJson(exchange, 200, Map.of("timeline", brain.recallTimeline(null, null, null, 40)));
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/threads".equals(path)) {
                sendJson(exchange, 200, Map.of("openThreads", brain.listOpenThreads()));
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/garden".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                boolean apply = body.path("apply").asBoolean(false);
                sendJson(exchange, 200, brain.gardenInbox(apply));
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/notebooks".equals(path)) {
                sendJson(exchange, 200, Map.of("notebooks", StarterNotebooks.listSummaries()));
                return;
            }
            if ("POST".equals(method) && path.startsWith("/api/kronicle/notebooks/") && path.endsWith("/load")) {
                String notebookId = path.substring("/api/kronicle/notebooks/".length(), path.length() - "/load".length());
                sendJson(exchange, 200, brain.loadStarterNotebook(notebookId));
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/integrations".equals(path)) {
                sendJson(exchange, 200, PersonalIntegrationCatalog.summaryMap());
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/profile".equals(path)) {
                sendJson(exchange, 200, SpinProfileCatalog.loadProfile(brain.workspaceRoot()));
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/profile/toggle".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                String cid = body.path("componentId").asText("");
                if (cid.isBlank() || !body.has("enabled")) {
                    sendJson(exchange, 400, Map.of("error", "componentId and boolean enabled are required"));
                    return;
                }
                sendJson(exchange, 200, SpinProfileCatalog.setComponentEnabled(
                        brain.workspaceRoot(), cid, body.path("enabled").asBoolean()));
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/models/select".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                sendJson(exchange, 200, SpinProfileCatalog.selectModelSlot(
                        brain.workspaceRoot(),
                        body.path("slot").asText(""),
                        body.path("modelId").asText("")));
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/search".equals(path)) {
                Map<String, String> queryParams = parseQueryParams(exchange.getRequestURI().getRawQuery());
                String q = queryParams.getOrDefault("q", "").trim();
                int limit = 6;
                try {
                    if (queryParams.containsKey("limit")) limit = Integer.parseInt(queryParams.get("limit"));
                } catch (NumberFormatException ignored) { }
                sendJson(exchange, 200, brain.askPersonalBrain(q, limit));
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/clip".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                var entry = brain.clipSource(
                        body.path("title").asText(null),
                        body.path("urlOrSource").asText(null),
                        body.path("excerpt").asText(null),
                        body.path("commentary").asText(null),
                        readTags(body.get("tags")));
                sendJson(exchange, 200, entry);
                return;
            }
            if ("POST".equals(method) && "/api/kronicle/sync".equals(path)) {
                JsonNode body = readJsonBody(exchange);
                String vaultDir = body.path("vaultDir").asText("");
                Map<String, Object> out = new LinkedHashMap<>();
                if (!vaultDir.isBlank()) {
                    out.put("vaultSync", ObsidianBrainBridge.importVaultMarkdown(
                            brain, Path.of(vaultDir), body.path("maxItems").asInt(100)));
                }
                out.put("crawledSync", brain.syncCrawledMarkdown());
                sendJson(exchange, 200, out);
                return;
            }
            if ("GET".equals(method) && "/api/kronicle/models/status".equals(path)) {
                sendJson(exchange, 200, readLocalModelsStatus());
                return;
            }
            sendJson(exchange, 404, Map.of("error", "Not found: " + method + " " + path));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, Map.of("error", e.getMessage()));
        } catch (Exception e) {
            sendJson(exchange, 500, Map.of("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private JsonNode readJsonBody(HttpExchange exchange) throws IOException {
        byte[] raw = exchange.getRequestBody().readAllBytes();
        if (raw.length == 0) return mapper.createObjectNode();
        return mapper.readTree(raw);
    }

    private static List<String> readTags(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && !n.asText().isBlank()) out.add(n.asText().trim());
        }
        return out;
    }

    private void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private Map<String, Object> readLocalModelsStatus() throws IOException {
        SpinProfileCatalog.SpinProfileSnapshot profile = SpinProfileCatalog.loadProfile(brain.workspaceRoot());
        Path sharedCache = Path.of(System.getProperty("user.home", ".")).resolve(".cache").resolve("kompile").resolve("models").resolve("pipelines");
        Path wsModels = brain.workspaceRoot().resolve("data").resolve("models");
        Map<String, String> activeBySlot = new LinkedHashMap<>();
        activeBySlot.put("speech", "openai/whisper-base");
        activeBySlot.put("embeddingEnglish", profile.activeEmbeddingPreset());
        activeBySlot.put("visionOcr", profile.activeVisionOcrModel());
        Path selFile = brain.workspaceRoot().resolve("config").resolve("model-selections.json");
        if (Files.isRegularFile(selFile)) {
            JsonNode root = mapper.readTree(selFile.toFile());
            JsonNode sels = root.has("selections") ? root.path("selections") : root;
            if (sels.isObject()) {
                sels.fields().forEachRemaining(e -> {
                    if (e.getValue().isTextual() && !e.getValue().asText().isBlank()) {
                        activeBySlot.put(e.getKey(), e.getValue().asText().trim());
                    }
                });
            }
        }
        List<Map<String, Object>> slots = new ArrayList<>();
        for (var entry : activeBySlot.entrySet()) {
            String slot = entry.getKey();
            String ref = entry.getValue();
            String state;
            if (ref == null || ref.isBlank() || "none".equalsIgnoreCase(ref)) {
                state = "DISABLED";
            } else if (ref.startsWith("active-") || "provider".equalsIgnoreCase(ref)) {
                state = "PROVIDER_DELEGATED";
            } else {
                String sanitized = ref.replace("/", "_");
                boolean onDisk = Files.exists(sharedCache.resolve(sanitized)) || Files.exists(wsModels.resolve(sanitized));
                state = onDisk ? "READY" : "NOT_INSTALLED";
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("slot", slot);
            row.put("selected", ref);
            row.put("state", state);
            slots.add(row);
        }
        return Map.of("slots", slots, "installHint", "kronicle models install");
    }

    private static Map<String, String> parseQueryParams(String rawQuery) {
        Map<String, String> out = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return out;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                out.put(k, v);
            }
        }
        return out;
    }

    @Override
    public void close() {
        server.stop(0);
        try {
            if (connectionFile != null && Files.isRegularFile(connectionFile)) {
                JsonNode existing = mapper.readTree(connectionFile.toFile());
                if (runtimeId.equals(existing.path("runtimeId").asText(""))) {
                    Files.deleteIfExists(connectionFile);
                }
            }
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }
}
