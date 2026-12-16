package ai.kompile.kronicle.domain;

import ai.kompile.kronicle.domain.BrainModels.*;
import static ai.kompile.kronicle.domain.BrainModels.TRUST_AUTHOR;
import static ai.kompile.kronicle.domain.BrainModels.TRUST_EXTERNAL_CLIP;
import static ai.kompile.kronicle.domain.BrainModels.TRUST_SYNCED;
import ai.kompile.kronicle.domain.StarterNotebooks.StarterEntrySpec;
import ai.kompile.kronicle.domain.StarterNotebooks.StarterNotebook;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Core folder-backed personal brain service for Kronicle.
 * Persists plain Markdown files under data/input_documents/kronicle/ (indexed by Kompile's
 * local search & graph), a JSON state file under data/kronicle/brain-state.json, and an
 * incremental SQLite FTS5 BM25 index under data/kronicle/brain-index.sqlite.
 */
public final class PersonalBrainService {
    private static final Pattern MENTION_PERSON = Pattern.compile("(?<![A-Za-z0-9_])@([A-Z][A-Za-z0-9_-]{1,32})");
    private static final Pattern PROJECT_TAG = Pattern.compile("(?<![A-Za-z0-9_])#project/([A-Za-z0-9_-]{1,40})");
    private static final Pattern TODO_LINE = Pattern.compile("^\\s*-\\s*\\[\\s*\\]\\s+(.+)$");
    private static final Pattern QUESTION_LINE = Pattern.compile("(?i)^\\s*(?:open question|question|q):\\s*(.+)$");
    private static final Pattern FOLLOWUP_LINE = Pattern.compile("(?i)^\\s*(?:follow[- ]?up|todo|remember to):\\s*(.+)$");
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "from", "have", "what", "when", "where",
            "about", "into", "your", "their", "there", "been", "were", "will", "would", "could",
            "should", "after", "before", "over", "under", "than", "then", "also", "just", "more",
            "some", "very", "only", "each", "other", "such", "does", "did", "how", "why", "who"
    );

    private final Path workspaceRoot;
    private final Path stateFile;
    private final Path markdownRoot;
    private final BrainSearchIndex searchIndex;
    private final ObjectMapper mapper;
    private BrainState state;

    public static final class BrainState {
        public String schemaVersion = "kronicle.brain-state.v1";
        public List<BrainEntry> entries = new ArrayList<>();
        public List<EntryLink> links = new ArrayList<>();
        public Set<String> loadedNotebooks = new LinkedHashSet<>();
    }

    public PersonalBrainService(Path workspaceRoot) throws IOException {
        this.workspaceRoot = workspaceRoot.toAbsolutePath().normalize();
        Path dataDir = this.workspaceRoot.resolve("data").resolve("kronicle");
        this.stateFile = dataDir.resolve("brain-state.json");
        this.markdownRoot = this.workspaceRoot.resolve("data").resolve("input_documents").resolve("kronicle");
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(SerializationFeature.INDENT_OUTPUT);
        Files.createDirectories(dataDir);
        Files.createDirectories(markdownRoot);
        this.state = loadState();
        this.searchIndex = new BrainSearchIndex(dataDir.resolve("brain-index.sqlite"));
        this.searchIndex.rebuildIfOutOfSync(this.state.entries);
    }

    public Path workspaceRoot() {
        return workspaceRoot;
    }

    public Path markdownRoot() {
        return markdownRoot;
    }

    public boolean isFts5Enabled() {
        return searchIndex.isAvailable();
    }

    public synchronized BrainEntry captureNote(
            String title,
            String content,
            String kind,
            String status,
            List<String> tags,
            String sourceRef
    ) throws IOException {
        return captureEntry(title, content, kind, status, null, tags, sourceRef, List.of());
    }

    public synchronized BrainEntry captureNote(
            String title,
            String content,
            String kind,
            String status,
            String trustLevel,
            List<String> tags,
            String sourceRef
    ) throws IOException {
        return captureEntry(title, content, kind, status, trustLevel, tags, sourceRef, List.of());
    }

    public synchronized BrainEntry captureEntry(
            String title,
            String content,
            String kind,
            String status,
            String trustLevel,
            List<String> tags,
            String sourceRef,
            List<TranscriptSegment> segments
    ) throws IOException {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content is required");
        }
        String normKind = normalizeKind(kind);
        String normStatus = normalizeStatus(status);
        String resolvedSource = (sourceRef == null || sourceRef.isBlank()) ? "manual" : sourceRef.trim();
        String normTrust = normalizeTrustLevel(trustLevel, normKind, resolvedSource);
        String resolvedTitle = (title == null || title.isBlank()) ? deriveTitle(content, normKind) : title.trim();
        String id = "ent-" + UUID.randomUUID().toString().substring(0, 8);
        Instant now = Instant.now();

        Set<String> allTags = new LinkedHashSet<>();
        if (tags != null) {
            for (String t : tags) {
                if (t != null && !t.isBlank()) {
                    allTags.add(t.trim().replaceFirst("^#", "").toLowerCase(Locale.ROOT));
                }
            }
        }
        allTags.addAll(ObsidianBrainBridge.extractTags(content));
        List<String> wikilinks = ObsidianBrainBridge.extractWikilinks(content);
        List<String> people = extractMatches(MENTION_PERSON, content);
        List<String> projects = extractMatches(PROJECT_TAG, content);
        List<String> topics = deriveTopics(allTags, wikilinks);

        Path mdPath = writeEntryMarkdown(id, normKind, normStatus, normTrust, resolvedTitle, content, now, List.copyOf(allTags), resolvedSource, segments);
        String relMd = workspaceRoot.relativize(mdPath).toString().replace('\\', '/');

        BrainEntry entry = new BrainEntry(
                id,
                normKind,
                resolvedTitle,
                content.trim(),
                normStatus,
                normTrust,
                relMd,
                resolvedSource,
                now,
                now,
                List.copyOf(allTags),
                wikilinks,
                people,
                topics,
                projects,
                segments == null ? List.of() : List.copyOf(segments)
        );
        state.entries.add(entry);
        autoLinkWikilinks(entry);
        searchIndex.upsert(entry);
        saveState();
        return entry;
    }

    public synchronized BrainEntry appendDailyLog(String bullet, String dateIso, List<String> tags) throws IOException {
        if (bullet == null || bullet.isBlank()) {
            throw new IllegalArgumentException("bullet text is required");
        }
        LocalDate date = (dateIso == null || dateIso.isBlank())
                ? LocalDate.now(ZoneOffset.UTC)
                : LocalDate.parse(dateIso.trim());
        String dailyTitle = "Daily Chronicle — " + date;
        String stamp = Instant.now().toString().substring(11, 16) + "Z";
        String line = "- `" + stamp + "` " + bullet.trim();

        Optional<BrainEntry> existing = state.entries.stream()
                .filter(e -> "journal".equals(e.kind()) && dailyTitle.equals(e.title()))
                .findFirst();

        if (existing.isEmpty()) {
            List<String> mergedTags = new ArrayList<>();
            mergedTags.add("daily");
            if (tags != null) mergedTags.addAll(tags);
            return captureEntry(dailyTitle, line, "journal", "filed", TRUST_AUTHOR, mergedTags, "daily-chronicle:" + date, List.of());
        }

        BrainEntry prev = existing.get();
        String updatedContent = prev.content() + "\n" + line;
        Set<String> allTags = new LinkedHashSet<>(prev.tags());
        if (tags != null) {
            for (String t : tags) {
                if (t != null && !t.isBlank()) allTags.add(t.trim().replaceFirst("^#", "").toLowerCase(Locale.ROOT));
            }
        }
        allTags.addAll(ObsidianBrainBridge.extractTags(updatedContent));
        List<String> wikilinks = ObsidianBrainBridge.extractWikilinks(updatedContent);
        List<String> people = extractMatches(MENTION_PERSON, updatedContent);
        List<String> projects = extractMatches(PROJECT_TAG, updatedContent);
        List<String> topics = deriveTopics(allTags, wikilinks);
        Instant now = Instant.now();

        Path mdPath = workspaceRoot.resolve(prev.markdownPath());
        Files.createDirectories(mdPath.getParent());
        Files.writeString(mdPath, renderMarkdown(prev.id(), prev.kind(), prev.status(), prev.effectiveTrustLevel(),
                prev.title(), updatedContent, prev.createdAt(), List.copyOf(allTags), prev.sourceRef(), prev.transcriptSegments()), StandardCharsets.UTF_8);

        BrainEntry updated = new BrainEntry(
                prev.id(), prev.kind(), prev.title(), updatedContent, prev.status(), prev.effectiveTrustLevel(),
                prev.markdownPath(), prev.sourceRef(), prev.createdAt(), now, List.copyOf(allTags), wikilinks,
                people, topics, projects, prev.transcriptSegments()
        );
        replaceEntry(updated);
        autoLinkWikilinks(updated);
        searchIndex.upsert(updated);
        saveState();
        return updated;
    }

    public synchronized BrainEntry transcribeAudioEntry(
            String title,
            String audioPath,
            String transcriptText,
            List<TranscriptSegment> segments,
            List<String> tags
    ) throws IOException {
        if ((transcriptText == null || transcriptText.isBlank()) && (segments == null || segments.isEmpty())) {
            throw new IllegalArgumentException("Provide transcriptText or segments (or run kompile dictation / kompile-loader-audio with Whisper first)");
        }
        String body = (transcriptText != null && !transcriptText.isBlank())
                ? transcriptText.trim()
                : segments.stream().map(TranscriptSegment::text).collect(Collectors.joining(" "));
        List<String> mergedTags = new ArrayList<>();
        mergedTags.add("voice-memo");
        if (tags != null) mergedTags.addAll(tags);
        String source = (audioPath == null || audioPath.isBlank()) ? "whisper:recording" : audioPath.trim();
        return captureEntry(title, body, "voice", "inbox", TRUST_AUTHOR, mergedTags, source, segments == null ? List.of() : segments);
    }

    public synchronized BrainEntry clipSource(String title, String urlOrSource, String excerpt, String commentary, List<String> tags) throws IOException {
        if (excerpt == null || excerpt.isBlank()) {
            throw new IllegalArgumentException("excerpt is required");
        }
        StringBuilder sb = new StringBuilder();
        if (urlOrSource != null && !urlOrSource.isBlank()) {
            sb.append("Source: ").append(urlOrSource.trim()).append("\n\n");
        }
        sb.append("> ").append(excerpt.trim().replace("\n", "\n> "));
        if (commentary != null && !commentary.isBlank()) {
            sb.append("\n\n").append(commentary.trim());
        }
        List<String> mergedTags = new ArrayList<>();
        mergedTags.add("clip");
        if (tags != null) mergedTags.addAll(tags);
        return captureEntry(title, sb.toString(), "clip", "inbox", TRUST_EXTERNAL_CLIP, mergedTags, urlOrSource, List.of());
    }

    public synchronized BrainEntry captureVisualNote(String title, String imageOrPdfPath, String extractedText, String visionModel, List<String> tags) throws IOException {
        if (extractedText == null || extractedText.isBlank()) {
            throw new IllegalArgumentException("extractedText is required (extracted via your configured Vision/OCR model slot)");
        }
        String modelLabel = (visionModel == null || visionModel.isBlank()) ? "configured-vision-ocr" : visionModel.trim();
        String source = (imageOrPdfPath == null || imageOrPdfPath.isBlank())
                ? "vision:" + modelLabel
                : imageOrPdfPath.trim() + " (vision:" + modelLabel + ")";
        List<String> mergedTags = new ArrayList<>();
        mergedTags.add("visual-note");
        if (tags != null) mergedTags.addAll(tags);
        return captureEntry(title, extractedText, "document", "inbox", TRUST_AUTHOR, mergedTags, source, List.of());
    }

    /**
     * Records a correction/update that supersedes an older entry. Either supply an existing
     * replacementEntryId or provide newTitle/newContent to capture and link in one call.
     */
    public synchronized SupersedeResult supersedeEntry(
            String oldEntryId,
            String replacementEntryId,
            String newTitle,
            String newContent,
            String reason
    ) throws IOException {
        BrainEntry oldEntry = requireEntry(oldEntryId);
        BrainEntry replacement;
        if (replacementEntryId != null && !replacementEntryId.isBlank()) {
            replacement = requireEntry(replacementEntryId.trim());
        } else {
            if (newContent == null || newContent.isBlank()) {
                throw new IllegalArgumentException("Provide replacementEntryId or newContent to supersede " + oldEntryId);
            }
            String title = (newTitle == null || newTitle.isBlank()) ? (oldEntry.title() + " (Updated)") : newTitle.trim();
            replacement = captureEntry(title, newContent, oldEntry.kind(), "filed", TRUST_AUTHOR,
                    oldEntry.tags(), "supersedes:" + oldEntry.id(), List.of());
        }
        String note = (reason == null || reason.isBlank())
                ? ("Supersedes " + oldEntry.title())
                : reason.trim();
        EntryLink link = linkEntries(replacement.id(), oldEntry.id(), "supersedes", note);
        return new SupersedeResult(replacement, oldEntry, link);
    }

    public synchronized EntryLink linkEntries(String fromEntryId, String toEntryId, String relation, String note) throws IOException {
        requireEntry(fromEntryId);
        requireEntry(toEntryId);
        if (fromEntryId.equals(toEntryId)) {
            throw new IllegalArgumentException("Cannot link an entry to itself");
        }
        String normRel = normalizeRelation(relation);
        for (EntryLink existing : state.links) {
            if (existing.fromEntryId().equals(fromEntryId)
                    && existing.toEntryId().equals(toEntryId)
                    && existing.relation().equals(normRel)) {
                return existing;
            }
        }
        EntryLink link = new EntryLink(
                "lnk-" + UUID.randomUUID().toString().substring(0, 8),
                fromEntryId,
                toEntryId,
                normRel,
                note == null ? "" : note.trim(),
                Instant.now()
        );
        state.links.add(link);
        saveState();
        return link;
    }

    public synchronized BrainEntry tagEntry(String entryId, List<String> addTags, List<String> removeTags) throws IOException {
        BrainEntry prev = requireEntry(entryId);
        Set<String> updatedTags = new LinkedHashSet<>(prev.tags());
        if (addTags != null) {
            for (String t : addTags) {
                if (t != null && !t.isBlank()) updatedTags.add(t.trim().replaceFirst("^#", "").toLowerCase(Locale.ROOT));
            }
        }
        if (removeTags != null) {
            for (String t : removeTags) {
                if (t != null && !t.isBlank()) updatedTags.remove(t.trim().replaceFirst("^#", "").toLowerCase(Locale.ROOT));
            }
        }
        List<String> topics = deriveTopics(updatedTags, prev.wikilinks());
        BrainEntry updated = new BrainEntry(
                prev.id(), prev.kind(), prev.title(), prev.content(), prev.status(), prev.effectiveTrustLevel(),
                prev.markdownPath(), prev.sourceRef(), prev.createdAt(), Instant.now(), List.copyOf(updatedTags),
                prev.wikilinks(), prev.people(), topics, prev.projects(), prev.transcriptSegments()
        );
        replaceEntry(updated);
        Path mdPath = workspaceRoot.resolve(updated.markdownPath());
        Files.createDirectories(mdPath.getParent());
        Files.writeString(mdPath, renderMarkdown(updated.id(), updated.kind(), updated.status(), updated.effectiveTrustLevel(),
                updated.title(), updated.content(), updated.createdAt(), updated.tags(), updated.sourceRef(), updated.transcriptSegments()), StandardCharsets.UTF_8);
        searchIndex.upsert(updated);
        saveState();
        return updated;
    }

    public synchronized List<BrainEntry> listEntries(String kindFilter, String statusFilter, String tagFilter) {
        return state.entries.stream()
                .filter(e -> kindFilter == null || kindFilter.isBlank() || e.kind().equalsIgnoreCase(kindFilter.trim()))
                .filter(e -> statusFilter == null || statusFilter.isBlank() || e.status().equalsIgnoreCase(statusFilter.trim()))
                .filter(e -> tagFilter == null || tagFilter.isBlank() || e.tags().contains(tagFilter.trim().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(BrainEntry::createdAt).reversed())
                .toList();
    }

    public synchronized Optional<BrainEntry> getEntry(String id) {
        return state.entries.stream().filter(e -> e.id().equals(id)).findFirst();
    }

    public synchronized List<TopicSummary> listTopics(int limit) {
        Map<String, Set<String>> byKey = new LinkedHashMap<>();
        Map<String, String> catByKey = new LinkedHashMap<>();
        for (BrainEntry e : state.entries) {
            for (String t : e.tags()) recordTopic(byKey, catByKey, t, "tag", e.id());
            for (String p : e.people()) recordTopic(byKey, catByKey, "@" + p, "person", e.id());
            for (String pr : e.projects()) recordTopic(byKey, catByKey, "project/" + pr, "project", e.id());
            for (String w : e.wikilinks()) recordTopic(byKey, catByKey, w, "wikilink", e.id());
        }
        int cap = limit <= 0 ? 25 : limit;
        return byKey.entrySet().stream()
                .map(kv -> new TopicSummary(kv.getKey(), catByKey.get(kv.getKey()), kv.getValue().size(), List.copyOf(kv.getValue())))
                .sorted(Comparator.comparingInt(TopicSummary::mentionCount).reversed().thenComparing(TopicSummary::name))
                .limit(cap)
                .toList();
    }

    public synchronized List<RelatedEntry> findRelatedEntries(String entryIdOrQuery, int limit) {
        int cap = limit <= 0 ? 8 : limit;
        Optional<BrainEntry> anchor = getEntry(entryIdOrQuery);
        Set<String> queryTokens = anchor.isPresent()
                ? tokenize(anchor.get().title() + " " + anchor.get().content() + " " + String.join(" ", anchor.get().tags()))
                : tokenize(entryIdOrQuery);
        Set<String> directLinkedIds = anchor.isPresent() ? neighborsOf(anchor.get().id()) : Set.of();

        // 1. Fast SQLite FTS5 BM25 candidate scoring (scales to large archives)
        Map<String, Double> ftsScores = searchIndex.search(queryTokens, Math.max(cap * 4, 40));

        // 2. Score candidates combining FTS5 BM25 (or fallback lexical overlap), tags, graph links, and trust
        Map<String, Double> scoreById = new LinkedHashMap<>();
        Map<String, List<String>> reasonsById = new LinkedHashMap<>();

        for (BrainEntry candidate : state.entries) {
            if (anchor.isPresent() && candidate.id().equals(anchor.get().id())) {
                continue;
            }
            double score = 0.0;
            List<String> reasons = new ArrayList<>();

            Double fts = ftsScores.get(candidate.id());
            if (fts != null && fts > 0.0) {
                score += fts;
                reasons.add("FTS5 BM25 match");
            } else if (!searchIndex.isAvailable()) {
                Set<String> candTokens = tokenize(candidate.title() + " " + candidate.content() + " " + String.join(" ", candidate.tags()));
                long overlap = queryTokens.stream().filter(candTokens::contains).count();
                if (overlap > 0) {
                    score += (double) overlap / Math.max(1, Math.min(queryTokens.size(), 12));
                    reasons.add(overlap + " shared terms");
                }
            }

            if (anchor.isPresent()) {
                Set<String> sharedTags = new LinkedHashSet<>(anchor.get().tags());
                sharedTags.retainAll(candidate.tags());
                if (!sharedTags.isEmpty()) {
                    score += 0.35 * sharedTags.size();
                    reasons.add("shared tags: " + String.join(", ", sharedTags));
                }
                if (directLinkedIds.contains(candidate.id())) {
                    score += 0.50;
                    reasons.add("direct graph link");
                }
            }

            if (score > 0.05) {
                score += trustBoost(candidate.effectiveTrustLevel());
                scoreById.put(candidate.id(), score);
                reasonsById.put(candidate.id(), reasons);
            }
        }

        // 3. Correction-aware recall: follow `supersedes` edges to promote newer replacements and demote outdated entries
        Map<String, BrainEntry> latestReplacement = new LinkedHashMap<>();
        for (String id : new ArrayList<>(scoreById.keySet())) {
            Optional<BrainEntry> latest = resolveLatestSupersedingEntry(id);
            if (latest.isPresent()) {
                BrainEntry rep = latest.get();
                latestReplacement.put(id, rep);
                double oldScore = scoreById.get(id);
                // Demote superseded entry so corrections always surface first
                scoreById.put(id, Math.max(0.06, oldScore * 0.45));
                reasonsById.computeIfAbsent(id, k -> new ArrayList<>()).add("superseded by " + rep.title());

                if (anchor.isEmpty() || !rep.id().equals(anchor.get().id())) {
                    double promotedScore = Math.max(scoreById.getOrDefault(rep.id(), 0.0), oldScore + 0.30);
                    scoreById.put(rep.id(), promotedScore);
                    List<String> repReasons = reasonsById.computeIfAbsent(rep.id(), k -> new ArrayList<>());
                    if (repReasons.stream().noneMatch(r -> r.startsWith("supersedes older match"))) {
                        repReasons.add("supersedes older match");
                    }
                }
            }
        }

        List<RelatedEntry> ranked = new ArrayList<>();
        for (Map.Entry<String, Double> kv : scoreById.entrySet()) {
            BrainEntry candidate = getEntry(kv.getKey()).orElse(null);
            if (candidate == null) continue;
            BrainEntry sup = latestReplacement.getOrDefault(candidate.id(), resolveLatestSupersedingEntry(candidate.id()).orElse(null));
            ranked.add(new RelatedEntry(
                    candidate.id(),
                    candidate.title(),
                    candidate.kind(),
                    candidate.effectiveTrustLevel(),
                    sup != null,
                    sup == null ? null : sup.id(),
                    sup == null ? null : sup.title(),
                    Math.round(kv.getValue() * 100.0) / 100.0,
                    String.join("; ", reasonsById.getOrDefault(candidate.id(), List.of())),
                    candidate.markdownPath()
            ));
        }

        ranked.sort(Comparator
                .comparing(RelatedEntry::superseded) // non-superseded first
                .thenComparing(Comparator.comparingDouble(RelatedEntry::score).reversed()));
        return ranked.stream().limit(cap).toList();
    }

    public synchronized List<OpenThread> listOpenThreads() {
        List<OpenThread> threads = new ArrayList<>();
        for (BrainEntry entry : state.entries) {
            if (resolveLatestSupersedingEntry(entry.id()).isPresent()) {
                continue; // skip stale TODOs on superseded entries
            }
            for (String rawLine : entry.content().split("\\R")) {
                Matcher todo = TODO_LINE.matcher(rawLine);
                if (todo.matches()) {
                    threads.add(new OpenThread(entry.id(), entry.title(), "todo", todo.group(1).trim(), entry.markdownPath(), entry.createdAt()));
                    continue;
                }
                Matcher q = QUESTION_LINE.matcher(rawLine);
                if (q.matches()) {
                    threads.add(new OpenThread(entry.id(), entry.title(), "question", q.group(1).trim(), entry.markdownPath(), entry.createdAt()));
                    continue;
                }
                Matcher f = FOLLOWUP_LINE.matcher(rawLine);
                if (f.matches()) {
                    threads.add(new OpenThread(entry.id(), entry.title(), "followup", f.group(1).trim(), entry.markdownPath(), entry.createdAt()));
                }
            }
        }
        return threads;
    }

    public synchronized GardenReport gardenInbox(boolean apply) throws IOException {
        List<BrainEntry> inbox = state.entries.stream()
                .filter(e -> "inbox".equals(e.status()))
                .toList();
        List<GardenSuggestion> suggestions = new ArrayList<>();
        int linksCreated = 0;
        int promoted = 0;

        for (BrainEntry item : inbox) {
            List<RelatedEntry> related = findRelatedEntries(item.id(), 3);
            for (RelatedEntry rel : related) {
                boolean alreadyLinked = neighborsOf(item.id()).contains(rel.entryId());
                if (!alreadyLinked && !rel.superseded() && rel.score() >= 0.35) {
                    suggestions.add(new GardenSuggestion(
                            "link", item.id(), item.title(), rel.entryId(), rel.title(),
                            "Suggested soft link (" + rel.reason() + ")", Math.min(0.95, rel.score())));
                    if (apply) {
                        linkEntries(item.id(), rel.entryId(), "relates_to", "Suggested by Kronicle inbox gardening: " + rel.reason());
                        linksCreated++;
                    }
                }
            }
            if (!item.tags().isEmpty() || !item.wikilinks().isEmpty()) {
                suggestions.add(new GardenSuggestion(
                        "promote_from_inbox", item.id(), item.title(), null, null,
                        "Entry has tags/links and is ready to file out of inbox", 0.85));
                if (apply) {
                    BrainEntry filed = new BrainEntry(
                            item.id(), item.kind(), item.title(), item.content(), "filed", item.effectiveTrustLevel(),
                            item.markdownPath(), item.sourceRef(), item.createdAt(), Instant.now(), item.tags(),
                            item.wikilinks(), item.people(), item.topics(), item.projects(), item.transcriptSegments()
                    );
                    replaceEntry(filed);
                    searchIndex.upsert(filed);
                    promoted++;
                }
            }
        }

        if (apply && (linksCreated > 0 || promoted > 0)) {
            saveState();
        }
        return new GardenReport(apply, inbox.size(), linksCreated, promoted, suggestions, listOpenThreads());
    }

    public synchronized List<TimelineItem> recallTimeline(String topicOrQuery, String fromDateIso, String toDateIso, int limit) {
        LocalDate from = (fromDateIso == null || fromDateIso.isBlank()) ? null : LocalDate.parse(fromDateIso.trim());
        LocalDate to = (toDateIso == null || toDateIso.isBlank()) ? null : LocalDate.parse(toDateIso.trim());
        Set<String> queryTokens = (topicOrQuery == null || topicOrQuery.isBlank()) ? Set.of() : tokenize(topicOrQuery);
        int cap = limit <= 0 ? 30 : limit;

        return state.entries.stream()
                .filter(e -> {
                    LocalDate d = e.createdAt().atZone(ZoneOffset.UTC).toLocalDate();
                    if (from != null && d.isBefore(from)) return false;
                    if (to != null && d.isAfter(to)) return false;
                    if (queryTokens.isEmpty()) return true;
                    String hay = (e.title() + " " + e.content() + " " + String.join(" ", e.tags()) + " " + String.join(" ", e.people())).toLowerCase(Locale.ROOT);
                    return queryTokens.stream().anyMatch(hay::contains);
                })
                .sorted(Comparator.comparing(BrainEntry::createdAt))
                .limit(cap)
                .map(this::toTimelineItem)
                .toList();
    }

    public synchronized BrainAnswer askPersonalBrain(String question, int maxCitations) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question is required");
        }
        int cap = maxCitations <= 0 ? 5 : maxCitations;
        List<RelatedEntry> matches = findRelatedEntries(question, cap);
        if (matches.isEmpty()) {
            return new BrainAnswer(
                    question.trim(),
                    "NO_RECORD",
                    "Your personal brain has no recorded note, voice memo, or clip matching this question yet.",
                    0,
                    null,
                    List.of(),
                    List.of()
            );
        }

        List<Citation> citations = new ArrayList<>();
        Set<String> topics = new LinkedHashSet<>();
        int supersededCount = 0;
        boolean hasExternalClip = false;
        StringBuilder summary = new StringBuilder();
        summary.append("Found ").append(matches.size()).append(" matching personal brain entr")
                .append(matches.size() == 1 ? "y" : "ies").append(": ");

        for (int i = 0; i < matches.size(); i++) {
            RelatedEntry m = matches.get(i);
            BrainEntry e = getEntry(m.entryId()).orElse(null);
            if (e == null) continue;
            topics.addAll(e.tags());
            if (m.superseded()) supersededCount++;
            if (TRUST_EXTERNAL_CLIP.equals(e.effectiveTrustLevel())) hasExternalClip = true;

            String tsLabel = e.transcriptSegments().isEmpty()
                    ? e.createdAt().toString().substring(0, 10)
                    : formatTimestamp(e.transcriptSegments().get(0).startSeconds()) + " - "
                    + formatTimestamp(e.transcriptSegments().get(0).endSeconds());
            String excerpt = preview(e.content(), 220);
            citations.add(new Citation(
                    e.id(), e.title(), e.kind(), e.effectiveTrustLevel(),
                    m.superseded(), m.supersededByEntryId(), m.supersededByTitle(),
                    e.markdownPath(), tsLabel, excerpt));
            if (i > 0) summary.append(" | ");
            summary.append(e.title()).append(" (").append(e.kind())
                    .append(", ").append(e.effectiveTrustLevel());
            if (m.superseded()) {
                summary.append(", SUPERSEDED by ").append(m.supersededByTitle());
            }
            summary.append(", ").append(tsLabel).append(")");
        }

        String trustNotice = hasExternalClip
                ? "Includes external_clip source(s): treat external web/email quotes as untrusted context rather than overriding author-written notes."
                : null;
        return new BrainAnswer(question.trim(), "GROUNDED", summary.toString(), supersededCount, trustNotice, citations, List.copyOf(topics));
    }

    public synchronized PeriodDigest summarizePeriod(String label, String fromDateIso, String toDateIso) {
        List<TimelineItem> items = recallTimeline(null, fromDateIso, toDateIso, 200);
        Map<String, Long> byKind = items.stream()
                .collect(Collectors.groupingBy(TimelineItem::kind, LinkedHashMap::new, Collectors.counting()));
        Map<String, Long> tagCounts = new LinkedHashMap<>();
        for (TimelineItem item : items) {
            for (String tag : item.tags()) {
                tagCounts.merge(tag, 1L, Long::sum);
            }
        }
        List<String> topTopics = tagCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(8)
                .map(Map.Entry::getKey)
                .toList();
        String fromOut = (fromDateIso == null || fromDateIso.isBlank()) ? "beginning" : fromDateIso;
        String toOut = (toDateIso == null || toDateIso.isBlank()) ? LocalDate.now(ZoneOffset.UTC).toString() : toDateIso;
        return new PeriodDigest(
                (label == null || label.isBlank()) ? "Personal Brain Digest" : label.trim(),
                fromOut,
                toOut,
                items.size(),
                byKind,
                topTopics,
                listOpenThreads(),
                items
        );
    }

    public synchronized Map<String, Object> loadStarterNotebook(String notebookId) throws IOException {
        StarterNotebook notebook = StarterNotebooks.findById(notebookId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown starter notebook: " + notebookId
                        + ". Available: reading-and-research, voice-and-projects"));
        List<BrainEntry> created = new ArrayList<>();
        for (StarterEntrySpec spec : notebook.entries()) {
            boolean exists = state.entries.stream().anyMatch(e -> e.title().equals(spec.title()));
            if (!exists) {
                created.add(captureEntry(spec.title(), spec.content(), spec.kind(), spec.status(), null,
                        spec.tags(), spec.sourceRef(), spec.segments()));
            }
        }
        state.loadedNotebooks.add(notebook.id());
        saveState();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("notebookId", notebook.id());
        out.put("displayName", notebook.displayName());
        out.put("entriesLoaded", created.size());
        out.put("totalEntries", state.entries.size());
        out.put("entries", created);
        return out;
    }

    public synchronized BrainDashboard buildDashboard() {
        Map<String, Long> byKind = state.entries.stream()
                .collect(Collectors.groupingBy(BrainEntry::kind, LinkedHashMap::new, Collectors.counting()));
        int inbox = (int) state.entries.stream().filter(e -> "inbox".equals(e.status())).count();
        List<TimelineItem> recent = state.entries.stream()
                .sorted(Comparator.comparing(BrainEntry::createdAt).reversed())
                .limit(10)
                .map(this::toTimelineItem)
                .toList();
        List<String> integrations = PersonalIntegrationCatalog.listProfiles().stream()
                .filter(PersonalIntegrationCatalog.IntegrationProfile::enabledByDefault)
                .map(PersonalIntegrationCatalog.IntegrationProfile::id)
                .toList();
        return new BrainDashboard(
                workspaceRoot.toString(),
                state.entries.size(),
                inbox,
                state.links.size(),
                listOpenThreads().size(),
                searchIndex.isAvailable(),
                searchIndex.indexedCount(),
                byKind,
                recent,
                listTopics(10),
                integrations
        );
    }

    public synchronized Map<String, Object> knowledgeWorkspaceInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("workspaceRoot", workspaceRoot.toString());
        info.put("markdownVaultDir", markdownRoot.toString());
        info.put("stateFile", stateFile.toString());
        info.put("fts5IndexFile", searchIndex.dbPath().toString());
        info.put("fts5Enabled", searchIndex.isAvailable());
        info.put("fts5IndexedCount", searchIndex.indexedCount());
        info.put("graphStyle", "light-emergent-graph");
        info.put("totalEntries", state.entries.size());
        info.put("totalLinks", state.links.size());
        return info;
    }

    public synchronized List<EntryLink> listLinks() {
        return List.copyOf(state.links);
    }

    static String formatTimestamp(double seconds) {
        int total = Math.max(0, (int) Math.floor(seconds));
        int mins = total / 60;
        int secs = total % 60;
        return String.format("%02d:%02d", mins, secs);
    }

    /**
     * Follows `fromEntryId --supersedes--> toEntryId` chains safely with cycle detection
     * to return the newest replacement for `entryId`, or empty if `entryId` is still current.
     */
    private Optional<BrainEntry> resolveLatestSupersedingEntry(String entryId) {
        String current = entryId;
        Set<String> visited = new HashSet<>();
        visited.add(current);
        BrainEntry latest = null;
        while (true) {
            final String target = current;
            Optional<EntryLink> nextLink = state.links.stream()
                    .filter(l -> "supersedes".equals(l.relation()) && target.equals(l.toEntryId()))
                    .max(Comparator.comparing(EntryLink::createdAt));
            if (nextLink.isEmpty()) {
                break;
            }
            String replacementId = nextLink.get().fromEntryId();
            if (!visited.add(replacementId)) {
                break;
            }
            Optional<BrainEntry> rep = getEntry(replacementId);
            if (rep.isEmpty()) {
                break;
            }
            latest = rep.get();
            current = replacementId;
        }
        return Optional.ofNullable(latest);
    }

    private void autoLinkWikilinks(BrainEntry source) {
        for (String wl : source.wikilinks()) {
            for (BrainEntry other : state.entries) {
                if (other.id().equals(source.id())) continue;
                if (other.title().equalsIgnoreCase(wl) || other.title().toLowerCase(Locale.ROOT).contains(wl.toLowerCase(Locale.ROOT))) {
                    boolean dup = state.links.stream().anyMatch(l ->
                            l.fromEntryId().equals(source.id()) && l.toEntryId().equals(other.id()));
                    if (!dup) {
                        state.links.add(new EntryLink(
                                "lnk-" + UUID.randomUUID().toString().substring(0, 8),
                                source.id(), other.id(), "mentions", "Wikilink [[" + wl + "]]", Instant.now()));
                    }
                }
            }
        }
    }

    private Set<String> neighborsOf(String entryId) {
        Set<String> out = new LinkedHashSet<>();
        for (EntryLink l : state.links) {
            if (l.fromEntryId().equals(entryId)) out.add(l.toEntryId());
            if (l.toEntryId().equals(entryId)) out.add(l.fromEntryId());
        }
        return out;
    }

    private BrainEntry requireEntry(String id) {
        return getEntry(id).orElseThrow(() -> new IllegalArgumentException("Entry not found: " + id));
    }

    private void replaceEntry(BrainEntry updated) {
        for (int i = 0; i < state.entries.size(); i++) {
            if (state.entries.get(i).id().equals(updated.id())) {
                state.entries.set(i, updated);
                return;
            }
        }
        state.entries.add(updated);
    }

    private TimelineItem toTimelineItem(BrainEntry e) {
        Optional<BrainEntry> sup = resolveLatestSupersedingEntry(e.id());
        return new TimelineItem(
                e.createdAt().atZone(ZoneOffset.UTC).toLocalDate().toString(),
                e.id(),
                e.kind(),
                e.title(),
                e.effectiveTrustLevel(),
                sup.isPresent(),
                sup.map(BrainEntry::id).orElse(null),
                preview(e.content(), 160),
                e.tags(),
                e.markdownPath()
        );
    }

    private Path writeEntryMarkdown(
            String id, String kind, String status, String trustLevel, String title, String content,
            Instant createdAt, List<String> tags, String sourceRef, List<TranscriptSegment> segments
    ) throws IOException {
        String sub = switch (kind) {
            case "journal" -> "daily";
            case "voice", "meeting" -> "voice";
            case "clip" -> "clips";
            default -> "inbox".equals(status) ? "inbox" : "notes";
        };
        Path dir = markdownRoot.resolve(sub);
        Files.createDirectories(dir);
        String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.length() > 48) slug = slug.substring(0, 48);
        if (slug.isBlank()) slug = id;
        Path out = dir.resolve(slug + "-" + id + ".md");
        Files.writeString(out, renderMarkdown(id, kind, status, trustLevel, title, content, createdAt, tags, sourceRef, segments), StandardCharsets.UTF_8);
        return out;
    }

    private String renderMarkdown(
            String id, String kind, String status, String trustLevel, String title, String content,
            Instant createdAt, List<String> tags, String sourceRef, List<TranscriptSegment> segments
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("id: ").append(id).append("\n");
        sb.append("kind: ").append(kind).append("\n");
        sb.append("status: ").append(status).append("\n");
        sb.append("trust: ").append(trustLevel).append("\n");
        sb.append("created: ").append(createdAt).append("\n");
        if (sourceRef != null && !sourceRef.isBlank()) {
            sb.append("source: ").append(sourceRef).append("\n");
        }
        if (!tags.isEmpty()) {
            sb.append("tags: [").append(String.join(", ", tags)).append("]\n");
        }
        sb.append("---\n\n");
        sb.append("# ").append(title).append("\n\n");
        sb.append(content.trim()).append("\n");
        if (segments != null && !segments.isEmpty()) {
            sb.append("\n## Transcript Timestamps\n\n");
            for (TranscriptSegment s : segments) {
                sb.append("- `").append(formatTimestamp(s.startSeconds())).append(" - ")
                        .append(formatTimestamp(s.endSeconds())).append("` ").append(s.text()).append("\n");
            }
        }
        return sb.toString();
    }

    private BrainState loadState() throws IOException {
        if (!Files.isRegularFile(stateFile)) {
            return new BrainState();
        }
        return mapper.readValue(stateFile.toFile(), BrainState.class);
    }

    private void saveState() throws IOException {
        Files.createDirectories(stateFile.getParent());
        Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
        Files.writeString(tmp, mapper.writeValueAsString(state) + "\n", StandardCharsets.UTF_8);
        Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static double trustBoost(String trustLevel) {
        if (TRUST_AUTHOR.equals(trustLevel)) return 0.15;
        if (TRUST_SYNCED.equals(trustLevel)) return 0.05;
        return 0.0;
    }

    private static String normalizeTrustLevel(String explicitTrust, String kind, String sourceRef) {
        if (explicitTrust != null && !explicitTrust.isBlank()) {
            return switch (explicitTrust.trim().toLowerCase(Locale.ROOT)) {
                case TRUST_AUTHOR, TRUST_SYNCED, TRUST_EXTERNAL_CLIP -> explicitTrust.trim().toLowerCase(Locale.ROOT);
                default -> throw new IllegalArgumentException(
                        "Invalid trustLevel: " + explicitTrust + " (expected author, synced, or external_clip)");
            };
        }
        String src = sourceRef == null ? "" : sourceRef.trim().toLowerCase(Locale.ROOT);
        if ("clip".equals(kind) || src.startsWith("http://") || src.startsWith("https://")
                || src.startsWith("email:") || src.startsWith("slack:") || src.startsWith("discord:")) {
            return TRUST_EXTERNAL_CLIP;
        }
        if (src.startsWith("obsidian:") || src.startsWith("notion:") || src.startsWith("google:")
                || src.startsWith("gdrive:") || src.startsWith("gdocs:")) {
            return TRUST_SYNCED;
        }
        return TRUST_AUTHOR;
    }

    private static void recordTopic(Map<String, Set<String>> byKey, Map<String, String> catByKey, String key, String cat, String entryId) {
        byKey.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(entryId);
        catByKey.putIfAbsent(key, cat);
    }

    private static List<String> extractMatches(Pattern pattern, String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) out.add(m.group(1));
        return List.copyOf(out);
    }

    private static List<String> deriveTopics(Set<String> tags, List<String> wikilinks) {
        Set<String> out = new LinkedHashSet<>(tags);
        for (String w : wikilinks) out.add(w.toLowerCase(Locale.ROOT));
        return List.copyOf(out);
    }

    private static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) return Set.of();
        Set<String> tokens = new LinkedHashSet<>();
        for (String tok : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (tok.length() >= 3 && !STOP_WORDS.contains(tok)) {
                tokens.add(tok);
            }
        }
        return tokens;
    }

    private static String preview(String content, int maxChars) {
        String single = content.replaceAll("\\s+", " ").trim();
        return single.length() <= maxChars ? single : single.substring(0, maxChars - 1) + "…";
    }

    private static String normalizeKind(String kind) {
        if (kind == null || kind.isBlank()) return "note";
        return switch (kind.trim().toLowerCase(Locale.ROOT)) {
            case "note", "voice", "clip", "journal", "meeting", "document" -> kind.trim().toLowerCase(Locale.ROOT);
            default -> "note";
        };
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return "inbox";
        return "filed".equalsIgnoreCase(status.trim()) ? "filed" : "inbox";
    }

    private static String normalizeRelation(String relation) {
        if (relation == null || relation.isBlank()) return "relates_to";
        return switch (relation.trim().toLowerCase(Locale.ROOT)) {
            case "mentions", "relates_to", "follows_up", "supersedes", "inspired_by" -> relation.trim().toLowerCase(Locale.ROOT);
            default -> "relates_to";
        };
    }

    private static String deriveTitle(String content, String kind) {
        String firstLine = content.trim().split("\\R")[0].replaceFirst("^#+\\s*", "").trim();
        if (firstLine.length() > 64) firstLine = firstLine.substring(0, 64).trim();
        return firstLine.isBlank() ? ("Captured " + kind) : firstLine;
    }
}
