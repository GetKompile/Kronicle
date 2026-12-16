package ai.kompile.kronicle.mcp;

import ai.kompile.kronicle.domain.PersonalBrainService;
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

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--version".equals(arg)) {
                System.out.println(SERVER_NAME + " " + SERVER_VERSION);
                return;
            }
            if (arg.startsWith("--mcp.server.transport=")) {
                transport = arg.substring("--mcp.server.transport=".length());
            } else if ("--transport".equals(arg) && i + 1 < args.length) {
                transport = args[++i];
            } else if (arg.startsWith("--server.port=")) {
                port = Integer.parseInt(arg.substring("--server.port=".length()));
            } else if ("--port".equals(arg) && i + 1 < args.length) {
                port = Integer.parseInt(args[++i]);
            } else if (arg.startsWith("--workspace=")) {
                workspaceDir = Path.of(arg.substring("--workspace=".length()));
            }
        }

        String envWorkspace = System.getenv("KRONICLE_WORKSPACE");
        if (envWorkspace != null && !envWorkspace.isBlank() && System.getProperty("user.dir") == null) {
            workspaceDir = Path.of(envWorkspace);
        }

        String runtimeId = "kronicle-" + UUID.randomUUID().toString().substring(0, 8);
        PersonalBrainService brain = new PersonalBrainService(workspaceDir);
        final KronicleHttpApiServer[] apiRef = new KronicleHttpApiServer[1];
        KronicleToolRegistry registry = new KronicleToolRegistry(brain, () -> apiRef[0].connectionMetadata());

        try (KronicleHttpApiServer httpApi = new KronicleHttpApiServer(brain, registry.mapper(), runtimeId, port)) {
            apiRef[0] = httpApi;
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
