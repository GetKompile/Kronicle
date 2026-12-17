package ai.kompile.kronicle.mcp;

import ai.kompile.kronicle.domain.ObsidianBrainBridge;
import ai.kompile.kronicle.domain.PersonalBrainService;
import ai.kompile.kronicle.domain.VaultWatchService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Standalone Kronicle MCP Server (stdio JSON-RPC 2.0 + companion localhost HTTP domain API).
 */
public final class KronicleMcpServerApplication {
    public static final String SERVER_NAME = "kronicle-mcp-server";
    public static final String SERVER_VERSION = "0.1.0";
    public static final String PROTOCOL_VERSION = "2024-11-05";

    private KronicleMcpServerApplication() {}

    public static void main(String[] args) throws Exception {
        String transport = "stdio";
        int port = 0;
        Path workspaceDir = Path.of(System.getProperty("user.dir", "."));
        boolean explicitWorkspace = false;
        String cliCommand = null;
        List<String> cliArgs = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (cliCommand != null) {
                cliArgs.add(arg);
                continue;
            }
            if ("--version".equals(arg)) {
                System.out.println(SERVER_NAME + " " + SERVER_VERSION);
                return;
            }
            if ("--cli".equals(arg) && i + 1 < args.length) {
                cliCommand = args[++i];
            } else if (arg.startsWith("--mcp.server.transport=")) {
                transport = arg.substring("--mcp.server.transport=".length());
            } else if ("--transport".equals(arg) && i + 1 < args.length) {
                transport = args[++i];
            } else if (arg.startsWith("--server.port=")) {
                port = Integer.parseInt(arg.substring("--server.port=".length()));
            } else if ("--port".equals(arg) && i + 1 < args.length) {
                port = Integer.parseInt(args[++i]);
            } else if (arg.startsWith("--workspace=")) {
                workspaceDir = Path.of(arg.substring("--workspace=".length()));
                explicitWorkspace = true;
            } else if ("--workspace".equals(arg) && i + 1 < args.length) {
                workspaceDir = Path.of(args[++i]);
                explicitWorkspace = true;
            }
        }

        String envWorkspace = System.getenv("KRONICLE_WORKSPACE");
        if (!explicitWorkspace && envWorkspace != null && !envWorkspace.isBlank()) {
            workspaceDir = Path.of(envWorkspace.trim());
        }

        PersonalBrainService brain = new PersonalBrainService(workspaceDir);
        if (cliCommand != null) {
            runDirectCli(brain, cliCommand, cliArgs);
            return;
        }

        String runtimeId = "kronicle-" + UUID.randomUUID().toString().substring(0, 8);
        final KronicleHttpApiServer[] apiRef = new KronicleHttpApiServer[1];

        try (VaultWatchService watchService = new VaultWatchService(brain);
             KronicleHttpApiServer httpApi = new KronicleHttpApiServer(brain, new ObjectMapper()
                     .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                     .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS), runtimeId, port)) {
            watchService.start();
            apiRef[0] = httpApi;
            KronicleToolRegistry registry = new KronicleToolRegistry(brain, () -> apiRef[0].connectionMetadata(), watchService);
            System.err.println("[kronicle-mcp-server] Ready (transport=" + transport
                    + ", runtimeId=" + runtimeId
                    + ", api=" + httpApi.baseUrl()
                    + ", workspace=" + brain.workspaceRoot()
                    + ", tools=" + registry.tools().size() + ")");

            if ("http".equalsIgnoreCase(transport)) {
                Thread.currentThread().join();
            } else {
                serveStdio(registry, System.in, System.out);
            }
        }
    }

    private static void runDirectCli(PersonalBrainService brain, String command, List<String> args) throws Exception {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT);
        String joined = String.join(" ", args).trim();
        switch (command.toLowerCase(java.util.Locale.ROOT)) {
            case "capture" -> {
                if (joined.isBlank()) throw new IllegalArgumentException("Usage: kronicle capture \"<note text>\"");
                var entry = brain.captureNote(null, joined, "note", "inbox", List.of(), "cli");
                System.out.println("Captured [" + entry.id() + "] " + entry.title() + " -> " + entry.markdownPath());
            }
            case "daily" -> {
                if (joined.isBlank()) throw new IllegalArgumentException("Usage: kronicle daily \"<bullet>\"");
                var entry = brain.appendDailyLog(joined, null, List.of());
                System.out.println("Appended to " + entry.title() + " -> " + entry.markdownPath());
            }
            case "clip" -> {
                if (args.isEmpty() || args.get(0).isBlank()) throw new IllegalArgumentException("Usage: kronicle clip <url> [commentary]");
                String url = args.get(0).trim();
                String comment = args.size() > 1 ? String.join(" ", args.subList(1, args.size())).trim() : null;
                var entry = brain.clipSource(null, url, null, comment, List.of());
                System.out.println("Clipped [" + entry.id() + "] " + entry.title() + " -> " + entry.markdownPath());
            }
            case "search" -> {
                if (joined.isBlank()) throw new IllegalArgumentException("Usage: kronicle search \"<query>\"");
                var answer = brain.askPersonalBrain(joined, 8);
                System.out.println(mapper.writeValueAsString(answer));
            }
            case "sync" -> {
                Map<String, Object> summary = new LinkedHashMap<>();
                boolean watch = args.contains("--watch");
                String vaultArg = args.stream().filter(a -> !a.startsWith("--")).findFirst().orElse("");
                if (!vaultArg.isBlank()) {
                    Path vaultPath = Path.of(vaultArg);
                    summary.put("vaultSync", ObsidianBrainBridge.importVaultMarkdown(brain, vaultPath, 500));
                    if (watch) {
                        try (VaultWatchService ws = new VaultWatchService(brain)) {
                            summary.put("watchedFolders", ws.addWatchedFolder(vaultPath));
                        }
                    }
                }
                summary.put("crawledSync", brain.syncCrawledMarkdown());
                System.out.println(mapper.writeValueAsString(summary));
            }
            default -> throw new IllegalArgumentException("Unknown --cli command: " + command);
        }
    }

    public static void serveStdio(KronicleToolRegistry registry, InputStream in, OutputStream out) throws Exception {
        ObjectMapper mapper = registry.mapper();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));

        String line;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            JsonNode req;
            try {
                req = mapper.readTree(trimmed);
            } catch (Exception parseError) {
                writeResponse(writer, mapper, errorResponse(mapper, null, -32700, "Parse error: " + parseError.getMessage()));
                continue;
            }
            ObjectNode resp = handleRpcRequest(registry, req);
            if (resp != null) {
                writeResponse(writer, mapper, resp);
            }
        }
    }

    public static ObjectNode handleRpcRequest(KronicleToolRegistry registry, JsonNode req) {
        ObjectMapper mapper = registry.mapper();
        JsonNode id = req.get("id");
        String method = req.path("method").asText("");
        JsonNode params = req.path("params");

        if (method.startsWith("notifications/")) {
            return null;
        }

        try {
            Object result = switch (method) {
                case "initialize" -> Map.of(
                        "protocolVersion", params.path("protocolVersion").asText(PROTOCOL_VERSION),
                        "capabilities", Map.of(
                                "tools", Map.of("listChanged", false),
                                "resources", Map.of("listChanged", false),
                                "prompts", Map.of("listChanged", false)
                        ),
                        "serverInfo", Map.of("name", SERVER_NAME, "version", SERVER_VERSION)
                );
                case "ping" -> Map.of();
                case "tools/list" -> Map.of("tools", registry.listToolDescriptors());
                case "tools/call" -> {
                    String toolName = params.path("name").asText("");
                    JsonNode arguments = params.get("arguments");
                    try {
                        Object toolOutput = registry.invokeTool(toolName, arguments);
                        String jsonText = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(toolOutput);
                        yield Map.of(
                                "content", List.of(Map.of("type", "text", "text", jsonText)),
                                "isError", false
                        );
                    } catch (Exception toolError) {
                        yield Map.of(
                                "content", List.of(Map.of("type", "text", "text",
                                        "Error invoking " + toolName + ": " + toolError.getMessage())),
                                "isError", true
                        );
                    }
                }
                case "resources/list" -> Map.of("resources", registry.listResources());
                case "resources/read" -> {
                    String uri = params.path("uri").asText("");
                    yield Map.of("contents", List.of(Map.of(
                            "uri", uri,
                            "mimeType", "application/json",
                            "text", registry.readResource(uri)
                    )));
                }
                case "prompts/list" -> Map.of("prompts", registry.listPrompts());
                case "prompts/get" -> registry.getPrompt(params.path("name").asText(""), params.get("arguments"));
                default -> null;
            };

            if (result == null) {
                return errorResponse(mapper, id, -32601, "Method not found: " + method);
            }
            ObjectNode ok = mapper.createObjectNode();
            ok.put("jsonrpc", "2.0");
            if (id != null) ok.set("id", id);
            ok.set("result", mapper.valueToTree(result));
            return ok;
        } catch (Exception e) {
            return errorResponse(mapper, id, -32603, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static ObjectNode errorResponse(ObjectMapper mapper, JsonNode id, int code, String message) {
        ObjectNode err = mapper.createObjectNode();
        err.put("jsonrpc", "2.0");
        if (id != null) err.set("id", id);
        else err.putNull("id");
        Map<String, Object> errorObj = new LinkedHashMap<>();
        errorObj.put("code", code);
        errorObj.put("message", message);
        err.set("error", mapper.valueToTree(errorObj));
        return err;
    }

    private static void writeResponse(BufferedWriter writer, ObjectMapper mapper, ObjectNode resp) throws Exception {
        writer.write(mapper.writeValueAsString(resp));
        writer.newLine();
        writer.flush();
    }
}
