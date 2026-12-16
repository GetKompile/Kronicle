package ai.kompile.kronicle.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Manages Kronicle's curated personal-brain component toggles, capture/crawl presets,
 * and flexible local/hybrid model slots (Whisper speech, English + multilingual BGE
 * embeddings, optional reranker, swappable Vision/OCR, and active or local chat LLM).
 */
public final class SpinProfileCatalog {
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private SpinProfileCatalog() {}

    public record ComponentToggle(
            String id,
            String category,
            String displayName,
            String module,
            boolean enabled,
            String reason
    ) {}

    public record CapturePreset(
            String id,
            String displayName,
            String description,
            String pipelineId,
            Map<String, Object> chunking,
            Map<String, Object> mediaRouting,
            List<String> steps
    ) {}

    public record ModelPreset(
            String id,
            String slot, // speech | embedding-english | embedding-multilingual | reranker | vision-ocr | chat-llm
            String modelId,
            String runtime,
            boolean enabledByDefault,
            boolean flexibleSlot,
            int dimensions,
            String footprint,
            String notes
    ) {}

    public record SpinProfileSnapshot(
            String schemaVersion,
            String profileId,
            String defaultCapturePreset,
            String graphStyle,
            String activeVisionOcrModel,
            String activeEmbeddingPreset,
            List<ComponentToggle> components,
            List<CapturePreset> capturePresets,
            List<ModelPreset> modelPresets
    ) {}

    public static List<ComponentToggle> defaultComponents() {
        return List.of(
                // Built-in Kompile CLI extensions
                new ComponentToggle("builtin.knowledge", "extension", "Hybrid Personal Search", "kompile-cli", true,
                        "Fast hybrid lexical + semantic search across notes, transcripts, and clips"),
                new ComponentToggle("builtin.graph", "extension", "Lightweight Personal Graph", "kompile-cli", true,
                        "Emergent wikilink, tag, person, topic, and timeline graph without mandatory schemas"),
                new ComponentToggle("builtin.crawl", "extension", "Folder, Vault & App Ingestion", "kompile-cli", true,
                        "Crawls Markdown folders, Obsidian vaults, audio files, PDFs, and personal app feeds"),
                new ComponentToggle("builtin.model", "extension", "Flexible Local Models", "kompile-cli", true,
                        "Local model inventory, swapping, and opt-in provisioning"),
                new ComponentToggle("builtin.pipeline", "extension", "Audio & Vision/OCR Pipelines", "kompile-cli", true,
                        "Whisper transcription and swappable OCR/VLM pipelines for scans and screenshots"),
                new ComponentToggle("builtin.code", "extension", "Coding & Repo AST Tools", "kompile-cli", false,
                        "Disabled by default: Kronicle is a personal knowledge recorder, not a coding IDE"),

                // Personal capture & integration loaders
                new ComponentToggle("audio-loader", "loader", "Whisper Audio & Voice Loader", "kompile-loader-audio", true,
                        "Transcribes voice memos, meetings, lectures, and audio/video files with timestamps"),
                new ComponentToggle("dictation", "loader", "Live Voice Dictation", "kompile-cli", true,
                        "Microphone dictation and audio-file STT via Whisper or configured local STT command"),
                new ComponentToggle("obsidian-vault", "loader", "Obsidian Vault & NoteSync", "kronicle-domain", true,
                        "Bidirectional Markdown vault sync preserving [[wikilinks]], frontmatter, canvas, and file watch"),
                new ComponentToggle("workspace-feeds", "loader", "Personal App Feeds (Notion, Google, Email, Slack, Discord)", "kompile-sources", true,
                        "Zero-secret read-first sync for Notion, Drive/Gmail/Docs/Calendar, IMAP email, Slack, and Discord"),
                new ComponentToggle("web-and-markdown", "loader", "Web Clips & Markdown Folders", "kronicle-domain", true,
                        "Captures articles, quotes, bookmarks, and plain Markdown/text folders"),
                new ComponentToggle("vlm-ocr-flexible", "loader", "Swappable Vision / OCR (Scans, Screenshots, Whiteboards)", "kompile-ocr", true,
                        "Lazy-triggered on image PDFs, screenshots, and book/whiteboard photos using whichever Vision/OCR model is selected"),
                new ComponentToggle("ambient-gardening", "workflow", "Background Note Gardening", "kompile-cli", true,
                        "Suggests unlinked connections, duplicate notes, evolving thoughts, and forgotten open threads"),
                new ComponentToggle("excel-formula-graph", "loader", "Excel Formula Graph Loader", "kompile-loader-excel", false,
                        "Disabled by default; opt in if your personal brain tracks complex multi-tab spreadsheets"),
                new ComponentToggle("erp-11-connectors", "loader", "Enterprise ERP Connectors (11)", "kompile-source-erp", false,
                        "Belongs to Krucible for operational catalogs/ERPs; disabled in Kronicle"),

                // Optional heavier graph stages
                new ComponentToggle("step.ENRICHMENT", "pipeline-step", "Cross-Note Topic Summaries", "kompile-crawl-graph", false,
                        "Optional periodic clustering & topic summaries across long archives"),
                new ComponentToggle("step.LEARNING", "pipeline-step", "Formal Probabilistic Rule Learning", "kompile-graph-reasoning", false,
                        "Disabled by default to keep Kronicle lighter on formal ontologies than Krucible"),

                // Companion surfaces
                new ComponentToggle("companion.local-runtime", "companion", "Kompile Local Runtime", "kompile-local-runtime", true,
                        "Runs local Whisper, BGE embeddings, MiniLM reranker, Vision/OCR, and optional local LLMs"),
                new ComponentToggle("companion.contextual-intelligence", "companion", "Visual Graph Explorer (:8083)", "kompile-app-contextual-intelligence", false,
                        "Optional add-on for visual graph browsing when your personal brain grows large"),
                new ComponentToggle("companion.crawl-manager", "companion", "Scheduled Sync Runner (:8082)", "kompile-app-crawl-manager", false,
                        "Optional add-on for scheduled background NoteSync and large archive crawls"),
                new ComponentToggle("companion.coding-tools", "companion", "Coding Tools (:8084)", "kompile-app-coding-tools", false,
                        "Belongs to Kompile Coding Workbench; disabled in Kronicle")
        );
    }

    public static List<CapturePreset> listCapturePresets() {
        return List.of(
                new CapturePreset(
                        "personal-notes-and-voice",
                        "Notes, Voice Memos & Personal Vaults (Default)",
                        "Fast capture for Markdown notes, Obsidian vaults, Whisper audio/voice transcripts, and web clips with lightweight entity/wikilink graph extraction.",
                        "standard-text",
                        Map.of("chunkerName", "markdown-aware", "chunkSize", 900, "chunkOverlap", 120,
                                "options", Map.of("preserveWikilinks", true, "preserveTimestamps", true)),
                        Map.of("audioTranscription", "whisper", "pdfProcessingMode", "AUTO", "visionOcrModel", "auto"),
                        List.of("LOADING", "MARKDOWN_EXTRACTION", "CHUNKING", "LEXICAL_INDEX", "GRAPH_EXTRACTION", "VECTOR_INDEXING")
                ),
                new CapturePreset(
                        "scans-screenshots-and-books",
                        "Scans, Screenshots & Handwritten Notes",
                        "Triggers the selected flexible Vision/OCR model (e.g., smoldocling-256m, florence-2, or active multimodal chat model) on scanned PDFs, receipts, book pages, and whiteboard photos.",
                        "vlm-ocr-pdf",
                        Map.of("chunkerName", "markdown-aware", "chunkSize", 1000, "chunkOverlap", 150,
                                "options", Map.of("preserveHeadings", true)),
                        Map.of("audioTranscription", "whisper", "pdfProcessingMode", "AUTO", "useVlm", true, "visionOcrModel", "smoldocling-256m"),
                        List.of("LOADING", "MARKDOWN_EXTRACTION", "CHUNKING", "LEXICAL_INDEX", "GRAPH_EXTRACTION", "VECTOR_INDEXING")
                ),
                new CapturePreset(
                        "deep-archive-garden",
                        "Deep Archive & Cross-Month Gardening",
                        "Adds cross-document topic summaries and light entity linking across large multi-year vaults, emails, and meeting archives.",
                        "chat-model-document",
                        Map.of("chunkerName", "markdown-aware", "chunkSize", 1000, "chunkOverlap", 150,
                                "options", Map.of("preserveWikilinks", true, "preserveTimestamps", true)),
                        Map.of("audioTranscription", "whisper", "pdfProcessingMode", "AUTO", "visionOcrModel", "auto"),
                        List.of("LOADING", "MARKDOWN_EXTRACTION", "CHUNKING", "LEXICAL_INDEX", "GRAPH_EXTRACTION",
                                "VECTOR_INDEXING", "ENTITY_RESOLUTION", "ENRICHMENT")
                )
        );
    }

    public static Optional<CapturePreset> findCapturePreset(String presetId) {
        if (presetId == null || presetId.isBlank()) {
            return Optional.of(listCapturePresets().get(0));
        }
        String norm = presetId.trim().toLowerCase(Locale.ROOT);
        return listCapturePresets().stream().filter(p -> p.id().equals(norm)).findFirst();
    }

    public static List<ModelPreset> listModelPresets() {
        return List.of(
                // Speech / Audio — Whisper is the de facto standard
                new ModelPreset("speech-whisper-default", "speech", "whisper", "kompile-loader-audio / dictation", true, true, 0,
                        "Configurable (tiny/base/small/medium)",
                        "Default speech-to-text standard for voice memos, lectures, meetings, and audio/video files with timestamps."),

                // BGE Embeddings — both small/standard English AND larger/multilingual variants
                new ModelPreset("embedding-bge-small-en", "embedding-english", "bge-small-en-v1.5", "local-runtime (SameDiff)", false, true, 384,
                        "~150 MB disk / ~512 MB RAM",
                        "Compact, fast English embedding model for lightweight laptops and rapid note indexing (optimizerFp16=false)."),
                new ModelPreset("embedding-bge-base-en", "embedding-english", "bge-base-en-v1.5", "local-runtime (SameDiff)", true, true, 768,
                        "~450 MB disk / ~1 GB RAM",
                        "Balanced default English dense encoder for personal vaults, transcripts, and hybrid recall (optimizerFp16=false)."),
                new ModelPreset("embedding-bge-large-en", "embedding-english", "bge-large-en-v1.5", "local-runtime (SameDiff)", false, true, 1024,
                        "~1.3 GB disk / ~2 GB RAM",
                        "Higher-precision large English embedding model for dense research archives (optimizerFp16=false)."),
                new ModelPreset("embedding-bge-m3-multilingual", "embedding-multilingual", "bge-m3", "local-runtime (SameDiff)", true, true, 1024,
                        "~2.3 GB disk / ~4 GB RAM",
                        "Multilingual 8K-context encoder supporting 100+ languages and long notes/articles (optimizerFp16=false)."),

                // Optional Cross-Encoder Reranker
                new ModelPreset("reranker-minilm-l6", "reranker", "ms-marco-MiniLM-L-6-v2", "local-runtime (SameDiff)", true, true, 0,
                        "~100 MB disk / ~512 MB RAM",
                        "Fast cross-encoder reranker over BM25 + dense candidates to surface exact snippets and voice segments."),
                new ModelPreset("reranker-minilm-l12", "reranker", "ms-marco-MiniLM-L-12-v2", "local-runtime (SameDiff)", false, true, 0,
                        "~150 MB disk / ~768 MB RAM",
                        "Higher-accuracy reranker alternative when searching large multi-year archives."),

                // Flexible Vision / OCR slot (never hard-pinned to a single model)
                new ModelPreset("vision-ocr-smoldocling", "vision-ocr", "smoldocling-256m", "pipeline-serving (local-runtime)", false, true, 0,
                        "Compact 256M document VLM",
                        "Lightweight local document OCR & layout option for scanned PDFs, book pages, and receipts."),
                new ModelPreset("vision-ocr-florence2-base", "vision-ocr", "florence-2-base", "pipeline-serving (local-runtime)", false, true, 0,
                        "~1.1 GB disk / ~4 GB RAM",
                        "General-purpose local vision/OCR option for screenshots, diagrams, and whiteboard photos."),
                new ModelPreset("vision-ocr-florence2-large", "vision-ocr", "florence-2-large", "pipeline-serving (local-runtime)", false, true, 0,
                        "~3.1 GB disk / ~8 GB RAM",
                        "Higher-accuracy local vision/OCR option when hardware allows."),
                new ModelPreset("vision-ocr-multimodal-chat", "vision-ocr", "active-multimodal-chat", "Active cloud or local multimodal provider", true, true, 0,
                        "Zero local VLM download",
                        "Flexible default: uses your active multimodal model or swaps cleanly to any local VLM via vlm_model_definition."),

                // Synthesis / Chat LLM
                new ModelPreset("chat-llm-flexible", "chat-llm", "active-provider-or-kompile-local", "Existing AI account or kompile-local GGUF/SDZ", true, true, 0,
                        "Flexible (cloud or local)",
                        "Bring Claude, ChatGPT, Gemini, Copilot, OpenRouter — or run fully offline with kompile-local.")
        );
    }

    public static SpinProfileSnapshot loadProfile(Path workspaceRoot) throws IOException {
        Map<String, Object> overrides = readOverrides(workspaceRoot);
        @SuppressWarnings("unchecked")
        Map<String, Boolean> toggleOverrides = overrides.get("toggles") instanceof Map<?, ?> m
                ? castBooleanMap(m)
                : Map.of();

        List<ComponentToggle> merged = new ArrayList<>();
        for (ComponentToggle base : defaultComponents()) {
            boolean enabled = toggleOverrides.getOrDefault(base.id(), base.enabled());
            merged.add(new ComponentToggle(base.id(), base.category(), base.displayName(), base.module(), enabled, base.reason()));
        }

        String activeVision = String.valueOf(overrides.getOrDefault("activeVisionOcrModel", "active-multimodal-chat"));
        String activeEmbedding = String.valueOf(overrides.getOrDefault("activeEmbeddingPreset", "embedding-bge-base-en"));

        return new SpinProfileSnapshot(
                "kronicle.spin-profile.v1",
                "kronicle-personal-brain",
                "personal-notes-and-voice",
                "light-emergent-graph",
                activeVision,
                activeEmbedding,
                List.copyOf(merged),
                listCapturePresets(),
                listModelPresets()
        );
    }

    public static ComponentToggle setComponentEnabled(Path workspaceRoot, String componentId, boolean enabled) throws IOException {
        if (componentId == null || componentId.isBlank()) {
            throw new IllegalArgumentException("componentId is required");
        }
        String trimmed = componentId.trim();
        ComponentToggle match = defaultComponents().stream()
                .filter(c -> c.id().equals(trimmed))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown Kronicle component: " + trimmed));

        Map<String, Object> overrides = new LinkedHashMap<>(readOverrides(workspaceRoot));
        @SuppressWarnings("unchecked")
        Map<String, Boolean> toggles = new LinkedHashMap<>(
                overrides.get("toggles") instanceof Map<?, ?> m ? castBooleanMap(m) : Map.of());
        toggles.put(match.id(), enabled);
        overrides.put("toggles", toggles);
        writeOverrides(workspaceRoot, overrides);
        return new ComponentToggle(match.id(), match.category(), match.displayName(), match.module(), enabled, match.reason());
    }

    public static SpinProfileSnapshot selectModelSlot(Path workspaceRoot, String slot, String modelIdOrPresetId) throws IOException {
        if (slot == null || slot.isBlank() || modelIdOrPresetId == null || modelIdOrPresetId.isBlank()) {
            throw new IllegalArgumentException("slot and modelId are required");
        }
        String normSlot = slot.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> overrides = new LinkedHashMap<>(readOverrides(workspaceRoot));
        switch (normSlot) {
            case "vision-ocr", "vision", "ocr" -> overrides.put("activeVisionOcrModel", modelIdOrPresetId.trim());
            case "embedding", "embeddings", "embedding-english", "embedding-multilingual" ->
                    overrides.put("activeEmbeddingPreset", modelIdOrPresetId.trim());
            default -> throw new IllegalArgumentException("Unsupported swappable slot: " + slot
                    + " (expected vision-ocr or embedding)");
        }
        writeOverrides(workspaceRoot, overrides);
        return loadProfile(workspaceRoot);
    }

    private static Path overridesPath(Path workspaceRoot) {
        return workspaceRoot.toAbsolutePath().normalize().resolve("config").resolve("kronicle-profile-overrides.json");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readOverrides(Path workspaceRoot) throws IOException {
        Path file = overridesPath(workspaceRoot);
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        return MAPPER.readValue(file.toFile(), Map.class);
    }

    private static Map<String, Boolean> castBooleanMap(Map<?, ?> raw) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            if (e.getKey() != null && e.getValue() instanceof Boolean b) {
                out.put(String.valueOf(e.getKey()), b);
            }
        }
        return out;
    }

    private static void writeOverrides(Path workspaceRoot, Map<String, Object> data) throws IOException {
        Path file = overridesPath(workspaceRoot);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, MAPPER.writeValueAsString(data) + "\n", StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
