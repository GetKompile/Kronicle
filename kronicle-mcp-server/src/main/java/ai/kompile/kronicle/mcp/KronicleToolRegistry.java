package ai.kompile.kronicle.mcp;

import ai.kompile.kronicle.domain.BrainModels.TranscriptSegment;
import ai.kompile.kronicle.domain.ObsidianBrainBridge;
import ai.kompile.kronicle.domain.PersonalBrainService;
import ai.kompile.kronicle.domain.PersonalIntegrationCatalog;
import ai.kompile.kronicle.domain.SpinProfileCatalog;
import ai.kompile.kronicle.domain.StarterNotebooks;
import ai.kompile.kronicle.domain.VaultWatchService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Bundled Kronicle personal-brain MCP tool, resource, and prompt registry.
 */
public final class KronicleToolRegistry {
    private final PersonalBrainService brain;
    private final Supplier<Map<String, Object>> connectionSupplier;
    private final VaultWatchService watchService;
    private final ObjectMapper mapper;
    private final List<ToolDef> tools = new ArrayList<>();

    public record ToolDef(String name, String description, ObjectNode inputSchema, ToolHandler handler) {}

    @FunctionalInterface
    public interface ToolHandler {
        Object invoke(JsonNode args) throws Exception;
    }

    public KronicleToolRegistry(PersonalBrainService brain, Supplier<Map<String, Object>> connectionSupplier) {
        this(brain, connectionSupplier, null);
    }

    public KronicleToolRegistry(
            PersonalBrainService brain,
            Supplier<Map<String, Object>> connectionSupplier,
            VaultWatchService watchService) {
        this.brain = brain;
        this.connectionSupplier = connectionSupplier;
        this.watchService = watchService;
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        registerAllTools();
    }

    public ObjectMapper mapper() {
        return mapper;
    }

    public List<ToolDef> tools() {
        return List.copyOf(tools);
    }

    public Object invokeTool(String name, JsonNode args) throws Exception {
        for (ToolDef def : tools) {
            if (def.name().equals(name)) {
                return def.handler().invoke(args == null ? mapper.createObjectNode() : args);
            }
        }
        throw new IllegalArgumentException("Unknown Kronicle MCP tool: " + name);
    }

    public List<Map<String, Object>> listToolDescriptors() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDef def : tools) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", def.name());
            item.put("description", def.description());
            item.put("inputSchema", def.inputSchema());
            out.add(item);
        }
        return out;
    }

    public List<Map<String, Object>> listResources() {
        return List.of(
                Map.of("uri", "kronicle://dashboard", "name", "Kronicle Personal Brain Dashboard", "mimeType", "application/json",
                        "description", "Live read-only snapshot of recent captures, inbox count, open threads, top topics, and graph links."),
                Map.of("uri", "kronicle://inbox", "name", "Kronicle Capture Inbox", "mimeType", "application/json",
                        "description", "Unfiled notes, voice memos, clips, and visual captures waiting for light gardening."),
                Map.of("uri", "kronicle://timeline/recent", "name", "Recent Chronicle Timeline", "mimeType", "application/json",
                        "description", "Chronological view of the most recent recorded entries."),
                Map.of("uri", "kronicle://topics", "name", "Emergent Topics, People & Tags", "mimeType", "application/json",
                        "description", "Soft tags, wikilinks, @people, and #project mentions across the personal brain."),
                Map.of("uri", "kronicle://profile", "name", "Kronicle Spin Profile & Flexible Models", "mimeType", "application/json",
                        "description", "Enabled/disabled components, capture presets, Whisper speech, English + multilingual BGE, and swappable Vision/OCR slots."),
                Map.of("uri", "kronicle://integrations", "name", "Personal Integrations Catalog", "mimeType", "application/json",
                        "description", "Pre-configured personal integrations (Obsidian, Notion, Google, Email IMAP, Slack, Discord, Web & Markdown).")
        );
    }

    public String readResource(String uri) throws Exception {
        Object payload = switch (uri) {
            case "kronicle://dashboard" -> brain.buildDashboard();
            case "kronicle://inbox" -> Map.of("inbox", brain.listEntries(null, "inbox", null));
            case "kronicle://timeline/recent" -> Map.of("timeline", brain.recallTimeline(null, null, null, 25));
            case "kronicle://topics" -> Map.of("topics", brain.listTopics(30));
            case "kronicle://profile" -> SpinProfileCatalog.loadProfile(brain.workspaceRoot());
            case "kronicle://integrations" -> PersonalIntegrationCatalog.summaryMap();
            default -> throw new IllegalArgumentException("Unknown Kronicle resource URI: " + uri);
        };
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
    }

    public List<Map<String, Object>> listPrompts() {
        return List.of(
                Map.of("name", "daily-capture", "description", "Append a quick thought, quote, or follow-up to today's Daily Chronicle."),
                Map.of("name", "garden-inbox", "description", "Review unfiled inbox notes & voice memos, suggest soft links, and extract open threads."),
                Map.of("name", "recall-topic", "description", "Build a chronological timeline of what you recorded about a topic or person with citations."),
                Map.of("name", "weekly-digest", "description", "Summarize recent captures, top topics, and unresolved questions/TODOs."),
                Map.of("name", "transcribe-and-connect", "description", "Record a Whisper voice transcript and connect it to existing notes in your personal graph.")
        );
    }

    public Map<String, Object> getPrompt(String name, JsonNode args) {
        String topic = args == null ? "" : args.path("topic").asText("");
        String text = switch (name) {
            case "daily-capture" -> "Capture the user's thought with append_daily_log (or capture_note if longer), preserve [[wikilinks]] and #tags, and surface any related entries.";
            case "garden-inbox" -> "Call garden_inbox(apply=false) first to preview suggested links and promotions, summarize the proposals clearly, and apply only after confirmation.";
            case "recall-topic" -> "Call recall_timeline and ask_personal_brain for '" + topic + "' and return a chronological summary with exact note and timestamp citations.";
            case "weekly-digest" -> "Call summarize_period and list_open_threads to produce a concise weekly digest grounded strictly in recorded entries.";
            case "transcribe-and-connect" -> "Save the Whisper transcript with transcribe_audio_entry, then call find_related_entries to propose soft links to prior notes.";
            default -> throw new IllegalArgumentException("Unknown Kronicle prompt: " + name);
        };
        return Map.of(
                "description", name,
                "messages", List.of(Map.of("role", "user", "content", Map.of("type", "text", "text", text)))
        );
    }

    private void registerAllTools() {
        // 1. Capture & Recording
        register("capture_note",
                "Capture a plain Markdown note or thought into Kronicle's inbox or filed notes with automatic #tag, [[wikilink]], and @person detection.",
                schema(Map.of(
                        "title", prop("string", "Optional title (derived from first line if omitted)"),
                        "content", prop("string", "Note text in Markdown"),
                        "kind", prop("string", "note | voice | clip | journal | meeting | document (default: note)"),
                        "status", prop("string", "inbox | filed (default: inbox)"),
                        "trustLevel", prop("string", "Optional trust label: author | synced | external_clip (auto-inferred if omitted)"),
                        "tags", arrayProp("string", "Optional soft tags"),
                        "sourceRef", prop("string", "Optional source label or URL")
                ), List.of("content")),
                args -> brain.captureNote(
                        args.path("title").asText(null),
                        args.path("content").asText(""),
                        args.path("kind").asText("note"),
                        args.path("status").asText("inbox"),
                        args.path("trustLevel").asText(null),
                        readStringList(args.get("tags")),
                        args.path("sourceRef").asText("manual")));

        register("append_daily_log",
                "Append a timestamped bullet entry to today's (or a specified date's) Daily Chronicle note.",
                schema(Map.of(
                        "bullet", prop("string", "Thought, event, or log line to append"),
                        "date", prop("string", "Optional ISO date YYYY-MM-DD (defaults to today UTC)"),
                        "tags", arrayProp("string", "Optional soft tags")
                ), List.of("bullet")),
                args -> brain.appendDailyLog(
                        args.path("bullet").asText(""),
                        args.path("date").asText(null),
                        readStringList(args.get("tags"))));

        register("transcribe_audio_entry",
                "Record a Whisper voice memo or meeting transcript entry with optional timestamped segments and link it into the personal graph.",
                schema(Map.of(
                        "title", prop("string", "Title for the voice memo or meeting"),
                        "audioPath", prop("string", "Path or filename of the source audio/video recording"),
                        "transcriptText", prop("string", "Full transcript text (if segments are omitted)"),
                        "segments", arrayOfObjectsProp("Optional Whisper segments [{startSeconds, endSeconds, text}]"),
                        "tags", arrayProp("string", "Optional soft tags")
                ), List.of()),
                args -> brain.transcribeAudioEntry(
                        args.path("title").asText(null),
                        args.path("audioPath").asText(null),
                        args.path("transcriptText").asText(null),
                        readSegments(args.get("segments")),
                        readStringList(args.get("tags"))));

        register("clip_source",
                "Clip a quote, article excerpt, or fetch a public http(s) URL directly with source attribution and optional personal commentary.",
                schema(Map.of(
                        "title", prop("string", "Clip title (auto-extracted from page title when fetching a URL)"),
                        "urlOrSource", prop("string", "Public http(s) URL, book title, or source reference"),
                        "excerpt", prop("string", "Quoted passage or clipped content (optional when urlOrSource is an http(s) URL)"),
                        "commentary", prop("string", "Optional personal reflection"),
                        "tags", arrayProp("string", "Optional soft tags")
                ), List.of()),
                args -> brain.clipSource(
                        args.path("title").asText(null),
                        args.path("urlOrSource").asText(null),
                        args.path("excerpt").asText(null),
                        args.path("commentary").asText(null),
                        readStringList(args.get("tags"))));

        register("capture_visual_note",
                "Save extracted text from a screenshot, whiteboard photo, book page, or scanned PDF captured via your selected Vision/OCR model slot.",
                schema(Map.of(
                        "title", prop("string", "Title for the visual note"),
                        "imageOrPdfPath", prop("string", "Source image or scanned PDF path"),
                        "extractedText", prop("string", "OCR / vision-extracted text (optional if a local Vision/OCR model slot is configured)"),
                        "visionModel", prop("string", "Optional Vision/OCR model override"),
                        "tags", arrayProp("string", "Optional soft tags")
                ), List.of()),
                args -> brain.captureVisualNote(
                        args.path("title").asText(null),
                        args.path("imageOrPdfPath").asText(null),
                        args.path("extractedText").asText(null),
                        args.path("visionModel").asText(null),
                        readStringList(args.get("tags"))));

        // 2. Light Graph & Background Gardening
        register("link_entries",
                "Create a lightweight graph link between two personal brain entries without requiring a formal ontology.",
                schema(Map.of(
                        "fromEntryId", prop("string", "Source entry ID"),
                        "toEntryId", prop("string", "Target entry ID"),
                        "relation", prop("string", "mentions | relates_to | follows_up | supersedes | inspired_by"),
                        "note", prop("string", "Optional short explanation of the connection")
                ), List.of("fromEntryId", "toEntryId")),
                args -> brain.linkEntries(
                        args.path("fromEntryId").asText(""),
                        args.path("toEntryId").asText(""),
                        args.path("relation").asText("relates_to"),
                        args.path("note").asText("")));

        register("supersede_entry",
                "Record a correction or updated decision that supersedes an older entry so ask_personal_brain and recall_timeline automatically surface the newest version first.",
                schema(Map.of(
                        "oldEntryId", prop("string", "ID of the outdated entry being superseded"),
                        "replacementEntryId", prop("string", "Optional existing replacement entry ID"),
                        "newTitle", prop("string", "Optional title for a newly created replacement entry"),
                        "newContent", prop("string", "Updated content when creating a replacement entry inline"),
                        "reason", prop("string", "Short explanation of why the decision or fact changed")
                ), List.of("oldEntryId")),
                args -> brain.supersedeEntry(
                        args.path("oldEntryId").asText(""),
                        args.path("replacementEntryId").asText(null),
                        args.path("newTitle").asText(null),
                        args.path("newContent").asText(null),
                        args.path("reason").asText(null)));

        register("tag_entry",
                "Add or remove soft tags on an existing personal brain entry.",
                schema(Map.of(
                        "entryId", prop("string", "Entry ID"),
                        "addTags", arrayProp("string", "Tags to add"),
                        "removeTags", arrayProp("string", "Tags to remove")
                ), List.of("entryId")),
                args -> brain.tagEntry(
                        args.path("entryId").asText(""),
                        readStringList(args.get("addTags")),
                        readStringList(args.get("removeTags"))));

        register("list_topics",
                "List emergent soft tags, [[wikilinks]], @people, and #project mentions across the personal brain.",
                schema(Map.of("limit", prop("integer", "Max topics to return (default: 25)")), List.of()),
                args -> Map.of("topics", brain.listTopics(args.path("limit").asInt(25))));

        register("find_related_entries",
                "Find related notes, voice memos, and clips by entry ID or free-text query using lexical, tag, and graph neighborhood signals.",
                schema(Map.of(
                        "entryIdOrQuery", prop("string", "Existing entry ID or search query"),
                        "limit", prop("integer", "Max related entries (default: 8)")
                ), List.of("entryIdOrQuery")),
                args -> Map.of("related", brain.findRelatedEntries(
                        args.path("entryIdOrQuery").asText(""),
                        args.path("limit").asInt(8))));

        register("garden_inbox",
                "Triage raw inbox captures: suggest soft links to related entries, identify items ready to file, and list open threads. Preview with apply=false before applying.",
                schema(Map.of("apply", prop("boolean", "If true, create suggested links and file ready inbox entries (default: false)"))),
                args -> brain.gardenInbox(args.path("apply").asBoolean(false)));

        register("list_open_threads",
                "Surface unchecked TODOs, open questions, and follow-ups across all notes and transcripts.",
                schema(Map.of(), List.of()),
                args -> Map.of("openThreads", brain.listOpenThreads()));

        // 3. Chronological Recall & Synthesis
        register("recall_timeline",
                "Build a chronological timeline of recorded entries filtered by topic/query and optional ISO date window.",
                schema(Map.of(
                        "topicOrQuery", prop("string", "Optional topic, person, or search terms"),
                        "fromDate", prop("string", "Optional start ISO date YYYY-MM-DD"),
                        "toDate", prop("string", "Optional end ISO date YYYY-MM-DD"),
                        "limit", prop("integer", "Max items (default: 30)")
                ), List.of()),
                args -> Map.of("timeline", brain.recallTimeline(
                        args.path("topicOrQuery").asText(null),
                        args.path("fromDate").asText(null),
                        args.path("toDate").asText(null),
                        args.path("limit").asInt(30))));

        register("ask_personal_brain",
                "Answer a question strictly from recorded personal notes, voice memos, and clips with exact file and timestamp citations (returns NO_RECORD if unrecorded).",
                schema(Map.of(
                        "question", prop("string", "Question to answer from your recorded knowledge"),
                        "maxCitations", prop("integer", "Max citations (default: 5)")
                ), List.of("question")),
                args -> brain.askPersonalBrain(
                        args.path("question").asText(""),
                        args.path("maxCitations").asInt(5)));

        register("summarize_period",
                "Generate a grounded daily, weekly, monthly, or custom period digest across recorded entries, top topics, and open threads.",
                schema(Map.of(
                        "label", prop("string", "Optional digest title"),
                        "fromDate", prop("string", "Optional start ISO date YYYY-MM-DD"),
                        "toDate", prop("string", "Optional end ISO date YYYY-MM-DD")
                ), List.of()),
                args -> brain.summarizePeriod(
                        args.path("label").asText(null),
                        args.path("fromDate").asText(null),
                        args.path("toDate").asText(null)));

        // 4. Workspace, Vault Sync, Starter Notebooks & Flexible Profile
        register("kronicle_dashboard",
                "Get the live read-only Kronicle Personal Brain dashboard snapshot.",
                schema(Map.of(), List.of()),
                args -> brain.buildDashboard());

        register("get_kronicle_connection",
                "Get the active Kronicle MCP/HTTP connection metadata and runtime ID for web panels.",
                schema(Map.of(), List.of()),
                args -> connectionSupplier.get());

        register("kronicle_knowledge_workspace",
                "Get authoritative local workspace paths (Markdown vault, state file, graph style, entry/link counts).",
                schema(Map.of(), List.of()),
                args -> brain.knowledgeWorkspaceInfo());

        register("sync_brain_source",
                "Idempotently import/watch a local Obsidian/Markdown vault, unify Kompile-crawled Markdown (Gmail/Notion/Drive/PDFs) into Kronicle's brain, or build a zero-secret sync plan for connected apps.",
                schema(Map.of(
                        "integrationId", prop("string", "obsidian | notion | google | email | slack | discord | web-and-markdown | crawled"),
                        "sourceRef", prop("string", "Optional source locator or local Obsidian vault path"),
                        "dryRun", prop("boolean", "Preview without writing (default: true)"),
                        "maxItems", prop("integer", "Max items to sync (default: 50)"),
                        "importLocalVaultPath", prop("string", "Optional local Obsidian/Markdown folder to upsert immediately"),
                        "watch", prop("boolean", "When true with importLocalVaultPath, register the folder for live file watching"),
                        "syncCrawledMarkdown", prop("boolean", "When true (or integrationId=crawled), unify data/markdown/* into the personal brain")
                ), List.of("integrationId")),
                args -> {
                    String integrationId = args.path("integrationId").asText("");
                    String localVault = args.path("importLocalVaultPath").asText("");
                    if ("crawled".equalsIgnoreCase(integrationId) || args.path("syncCrawledMarkdown").asBoolean(false)) {
                        var crawled = brain.syncCrawledMarkdown();
                        if (localVault.isBlank()) {
                            return Map.of("crawledSync", crawled);
                        }
                    }
                    if (!localVault.isBlank()) {
                        Path vaultPath = Path.of(localVault);
                        var imported = ObsidianBrainBridge.importVaultMarkdown(brain, vaultPath, args.path("maxItems").asInt(50));
                        var crawled = brain.syncCrawledMarkdown();
                        Map<String, Object> out = new LinkedHashMap<>();
                        out.put("vaultSync", imported);
                        out.put("crawledSync", crawled);
                        if (args.path("watch").asBoolean(false) && watchService != null) {
                            out.put("watchedFolders", watchService.addWatchedFolder(vaultPath));
                        }
                        return out;
                    }
                    return PersonalIntegrationCatalog.buildSyncPlan(
                            integrationId,
                            args.path("sourceRef").asText(null),
                            args.path("dryRun").asBoolean(true),
                            args.path("maxItems").asInt(25));
                });

        register("kronicle_profile",
                "Inspect or toggle Kronicle's curated component profile and swappable model slots (Whisper speech, BGE English/multilingual, Vision/OCR).",
                schema(Map.of(
                        "componentId", prop("string", "Optional component ID to toggle"),
                        "enabled", prop("boolean", "New enabled state when componentId is set"),
                        "modelSlot", prop("string", "Optional model slot to swap: vision-ocr | embedding"),
                        "modelId", prop("string", "Model or preset ID when modelSlot is set")
                ), List.of()),
                args -> {
                    String cid = args.path("componentId").asText("");
                    if (!cid.isBlank() && args.has("enabled")) {
                        SpinProfileCatalog.setComponentEnabled(brain.workspaceRoot(), cid, args.path("enabled").asBoolean());
                    }
                    String slot = args.path("modelSlot").asText("");
                    String modelId = args.path("modelId").asText("");
                    if (!slot.isBlank() && !modelId.isBlank()) {
                        return SpinProfileCatalog.selectModelSlot(brain.workspaceRoot(), slot, modelId);
                    }
                    return SpinProfileCatalog.loadProfile(brain.workspaceRoot());
                });

        register("load_starter_notebook",
                "Load one of Kronicle's built-in sample personal notebooks (reading-and-research or voice-and-projects) so you can explore capture, voice transcripts, and gardening immediately.",
                schema(Map.of(
                        "notebookId", prop("string", "reading-and-research | voice-and-projects (omit to list available notebooks)")
                ), List.of()),
                args -> {
                    String nid = args.path("notebookId").asText("");
                    if (nid.isBlank()) {
                        return Map.of("notebooks", StarterNotebooks.listSummaries());
                    }
                    return brain.loadStarterNotebook(nid);
                });
    }

    private void register(String name, String description, ObjectNode schema, ToolHandler handler) {
        tools.add(new ToolDef(name, description, schema, handler));
    }

    private ObjectNode schema(Map<String, ObjectNode> props) {
        return schema(props, List.of());
    }

    private ObjectNode schema(Map<String, ObjectNode> props, List<String> required) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", "object");
        ObjectNode pNode = root.putObject("properties");
        for (Map.Entry<String, ObjectNode> e : props.entrySet()) {
            pNode.set(e.getKey(), e.getValue());
        }
        if (!required.isEmpty()) {
            ArrayNode req = root.putArray("required");
            required.forEach(req::add);
        }
        return root;
    }

    private ObjectNode prop(String type, String description) {
        ObjectNode node = mapper.createObjectNode();
        node.put("type", type);
        node.put("description", description);
        return node;
    }

    private ObjectNode arrayProp(String itemType, String description) {
        ObjectNode node = mapper.createObjectNode();
        node.put("type", "array");
        node.put("description", description);
        node.putObject("items").put("type", itemType);
        return node;
    }

    private ObjectNode arrayOfObjectsProp(String description) {
        ObjectNode node = mapper.createObjectNode();
        node.put("type", "array");
        node.put("description", description);
        node.putObject("items").put("type", "object");
        return node;
    }

    private static List<String> readStringList(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && !n.asText().isBlank()) out.add(n.asText().trim());
        }
        return out;
    }

    private static List<TranscriptSegment> readSegments(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        List<TranscriptSegment> out = new ArrayList<>();
        for (JsonNode n : node) {
            String text = n.path("text").asText("");
            if (!text.isBlank()) {
                out.add(new TranscriptSegment(
                        n.path("startSeconds").asDouble(0.0),
                        n.path("endSeconds").asDouble(0.0),
                        text.trim()));
            }
        }
        return out;
    }
}
