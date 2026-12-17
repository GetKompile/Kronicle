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
            String slot, // speech | embeddingEnglish | embeddingMultilingual | reranker | visionOcr | chatLlm
            String modelId,
            String runtime,
            boolean enabledByDefault,
            boolean flexibleSlot,
            Integer dimensions,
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
        return listModelPresets(null);
    }

    /**
     * Load Kronicle's declarative model slots from {@code <workspace>/config/model-presets.json}
     * (falling back to lightweight slot pointers if the workspace has not been provisioned yet).
     * Architecture dimensions and disk/RAM footprints are NEVER hardcoded here; they are resolved
     * dynamically from actual model metadata by upstream {@code kompile local-models}.
     */
    @SuppressWarnings("unchecked")
    public static List<ModelPreset> listModelPresets(Path workspaceRoot) {
        if (workspaceRoot != null) {
            Path presetFile = workspaceRoot.toAbsolutePath().normalize()
                    .resolve("config").resolve("model-presets.json");
            if (Files.isRegularFile(presetFile)) {
                try {
                    Map<String, Object> doc = MAPPER.readValue(presetFile.toFile(), Map.class);
                    Object rawSlots = doc.get("slots");
                    if (rawSlots instanceof Map<?, ?> slotsMap) {
                        List<ModelPreset> fromConfig = new ArrayList<>();
                        for (Map.Entry<?, ?> entry : slotsMap.entrySet()) {
                            String slot = String.valueOf(entry.getKey());
                            if (!(entry.getValue() instanceof Map<?, ?> slotObj)) continue;
                            String def = slotObj.get("default") == null ? "" : String.valueOf(slotObj.get("default"));
                            String runtime = slotObj.get("runtime") == null ? "local-runtime" : String.valueOf(slotObj.get("runtime"));
                            boolean bootstrapByDefault = Boolean.TRUE.equals(slotObj.get("bootstrapByDefault"));
                            boolean flexible = !Boolean.FALSE.equals(slotObj.get("flexible"));
                            String notes = slotObj.get("notes") == null ? "" : String.valueOf(slotObj.get("notes"));
                            fromConfig.add(new ModelPreset(
                                    slot + ":" + def, slot, def, runtime,
                                    bootstrapByDefault, flexible, null, "dynamic (from model metadata)", notes));
                            if (slotObj.get("options") instanceof List<?> opts) {
                                for (Object optObj : opts) {
                                    String opt = optObj == null ? "" : String.valueOf(optObj).trim();
                                    if (opt.isEmpty() || opt.equals(def)) continue;
                                    fromConfig.add(new ModelPreset(
                                            slot + ":" + opt, slot, opt, runtime,
                                            false, flexible, null, "dynamic (from model metadata)", notes));
                                }
                            }
                        }
                        if (!fromConfig.isEmpty()) {
                            return List.copyOf(fromConfig);
                        }
                    }
                } catch (IOException ignored) {
                    // Fall back to minimal slot pointers below if config file is unreadable.
                }
            }
        }
        return List.of(
                new ModelPreset("speech:openai/whisper-base", "speech", "openai/whisper-base",
                        "kompile-loader-audio / dictation", true, true, null, "dynamic (from model metadata)",
                        "Default speech-to-text slot; install with 'kronicle models install --slot speech'."),
                new ModelPreset("embeddingEnglish:BAAI/bge-small-en-v1.5", "embeddingEnglish", "BAAI/bge-small-en-v1.5",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "Compact English embedding option (optimizerFp16=false)."),
                new ModelPreset("embeddingEnglish:BAAI/bge-base-en-v1.5", "embeddingEnglish", "BAAI/bge-base-en-v1.5",
                        "local-runtime", true, true, null, "dynamic (from model metadata)",
                        "Balanced default English embedding option (optimizerFp16=false)."),
                new ModelPreset("embeddingEnglish:BAAI/bge-large-en-v1.5", "embeddingEnglish", "BAAI/bge-large-en-v1.5",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "Larger English embedding option (optimizerFp16=false)."),
                new ModelPreset("embeddingMultilingual:BAAI/bge-m3", "embeddingMultilingual", "BAAI/bge-m3",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "Optional multilingual embedding option (optimizerFp16=false)."),
                new ModelPreset("reranker:cross-encoder/ms-marco-MiniLM-L-6-v2", "reranker", "cross-encoder/ms-marco-MiniLM-L-6-v2",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "Optional cross-encoder reranker."),
                new ModelPreset("visionOcr:active-multimodal-chat", "visionOcr", "active-multimodal-chat",
                        "provider", false, true, null, "provider-delegated",
                        "Swappable Vision/OCR slot — uses active multimodal provider or any HuggingFace VLM."),
                new ModelPreset("visionOcr:ds4sd/SmolDocling-256M-preview", "visionOcr", "ds4sd/SmolDocling-256M-preview",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "Compact local document VLM option."),
                new ModelPreset("visionOcr:microsoft/Florence-2-base", "visionOcr", "microsoft/Florence-2-base",
                        "local-runtime", false, true, null, "dynamic (from model metadata)",
                        "General-purpose local vision/OCR option."),
                new ModelPreset("chatLlm:active-provider-or-kompile-local", "chatLlm", "active-provider-or-kompile-local",
                        "provider", false, true, null, "provider-delegated",
                        "Uses active cloud provider or any local model via kompile local-models.")
        );
    }

    public static SpinProfileSnapshot loadProfile(Path workspaceRoot) throws IOException {
        Map<String, Object> overrides = readOverrides(workspaceRoot);
        Map<String, String> selections = readModelSelections(workspaceRoot);
        @SuppressWarnings("unchecked")
        Map<String, Boolean> toggleOverrides = overrides.get("toggles") instanceof Map<?, ?> m
                ? castBooleanMap(m)
                : Map.of();

        List<ComponentToggle> merged = new ArrayList<>();
        for (ComponentToggle base : defaultComponents()) {
            boolean enabled = toggleOverrides.getOrDefault(base.id(), base.enabled());
            merged.add(new ComponentToggle(base.id(), base.category(), base.displayName(), base.module(), enabled, base.reason()));
        }

        String activeVision = selections.getOrDefault("visionOcr",
                String.valueOf(overrides.getOrDefault("activeVisionOcrModel", "active-multimodal-chat")));
        String activeEmbedding = selections.getOrDefault("embeddingEnglish",
                String.valueOf(overrides.getOrDefault("activeEmbeddingPreset", "BAAI/bge-base-en-v1.5")));

        return new SpinProfileSnapshot(
                "kronicle.spin-profile.v1",
                "kronicle-personal-brain",
                "personal-notes-and-voice",
                "light-emergent-graph",
                activeVision,
                activeEmbedding,
                List.copyOf(merged),
                listCapturePresets(),
                listModelPresets(workspaceRoot)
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
        String canonicalSlot = switch (normSlot) {
            case "vision-ocr", "visionocr", "vision", "ocr" -> "visionOcr";
            case "embedding", "embeddings", "embedding-english", "embeddingenglish" -> "embeddingEnglish";
            case "embedding-multilingual", "embeddingmultilingual" -> "embeddingMultilingual";
            case "speech", "audio", "stt" -> "speech";
            case "reranker" -> "reranker";
            case "chat-llm", "chatllm", "llm" -> "chatLlm";
            default -> slot.trim();
        };
        Map<String, String> selections = new LinkedHashMap<>(readModelSelections(workspaceRoot));
        selections.put(canonicalSlot, modelIdOrPresetId.trim());
        writeModelSelections(workspaceRoot, selections);
        return loadProfile(workspaceRoot);
    }

    private static Path modelSelectionsPath(Path workspaceRoot) {
        return workspaceRoot.toAbsolutePath().normalize().resolve("config").resolve("model-selections.json");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> readModelSelections(Path workspaceRoot) throws IOException {
        Path file = modelSelectionsPath(workspaceRoot);
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        Map<String, Object> raw = MAPPER.readValue(file.toFile(), Map.class);
        Object nested = raw.get("selections");
        Map<?, ?> source = nested instanceof Map<?, ?> m ? m : raw;
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : source.entrySet()) {
            if (e.getKey() != null && e.getValue() instanceof String s && !s.isBlank()) {
                out.put(String.valueOf(e.getKey()), s.trim());
            }
        }
        return out;
    }

    private static void writeModelSelections(Path workspaceRoot, Map<String, String> selections) throws IOException {
        Path file = modelSelectionsPath(workspaceRoot);
        Files.createDirectories(file.getParent());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", "kompile.model-selections.v1");
        root.put("updatedAt", java.time.Instant.now().toString());
        root.put("selections", selections);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, MAPPER.writeValueAsString(root) + "\n", StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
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
