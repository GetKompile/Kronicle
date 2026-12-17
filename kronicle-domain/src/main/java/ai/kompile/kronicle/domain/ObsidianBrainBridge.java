package ai.kompile.kronicle.domain;

import ai.kompile.kronicle.domain.BrainModels.BrainEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Bidirectional Markdown / Obsidian vault bridge preserving [[wikilinks]],
 * #tags, and YAML frontmatter.
 */
public final class ObsidianBrainBridge {
    private static final Pattern WIKILINK = Pattern.compile("\\[\\[([^\\]|#]+)(?:[#|][^\\]]*)?\\]\\]");
    private static final Pattern HASHTAG = Pattern.compile("(?<![A-Za-z0-9_])#([A-Za-z][A-Za-z0-9_/-]{1,48})");

    private ObsidianBrainBridge() {}

    public record VaultImportResult(
            String vaultDir,
            int filesScanned,
            int entriesImported,
            int entriesCreated,
            int entriesUpdated,
            int entriesUnchanged,
            List<String> importedEntryIds
    ) {}

    public record VaultExportResult(
            String outputFile,
            String entryId,
            String title
    ) {}

    public static VaultImportResult importVaultMarkdown(PersonalBrainService brain, Path vaultDir, int maxFiles) throws IOException {
        if (vaultDir == null || !Files.isDirectory(vaultDir)) {
            throw new IllegalArgumentException("Vault directory does not exist: " + vaultDir);
        }
        int cap = maxFiles <= 0 ? 100 : Math.min(maxFiles, 1000);
        List<Path> mdFiles = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(vaultDir)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".md"))
                    .filter(p -> !p.toString().contains("/.obsidian/") && !p.toString().contains("\\.obsidian\\"))
                    .sorted()
                    .limit(cap)
                    .forEach(mdFiles::add);
        }

        List<String> importedIds = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        for (Path md : mdFiles) {
            PersonalBrainService.UpsertOutcome outcome = upsertSingleMarkdownFile(brain, vaultDir, md);
            if (outcome == null) continue;
            switch (outcome.status()) {
                case "created" -> {
                    created++;
                    importedIds.add(outcome.entry().id());
                }
                case "updated" -> {
                    updated++;
                    importedIds.add(outcome.entry().id());
                }
                default -> unchanged++;
            }
        }
        return new VaultImportResult(
                vaultDir.toAbsolutePath().normalize().toString(),
                mdFiles.size(),
                created + updated,
                created,
                updated,
                unchanged,
                importedIds);
    }

    /** Idempotently upsert a single Markdown file from a vault (used by batch import and VaultWatchService). */
    public static PersonalBrainService.UpsertOutcome upsertSingleMarkdownFile(
            PersonalBrainService brain, Path vaultDir, Path mdFile) throws IOException {
        if (mdFile == null || !Files.isRegularFile(mdFile)) return null;
        String raw = Files.readString(mdFile, StandardCharsets.UTF_8);
        if (raw.isBlank()) return null;
        String title = stripExtension(mdFile.getFileName().toString());
        String body = stripFrontmatter(raw);
        if (body.isBlank()) body = raw.trim();
        List<String> tags = extractTags(raw);
        Path normVault = vaultDir.toAbsolutePath().normalize();
        Path normFile = mdFile.toAbsolutePath().normalize();
        String rel = normFile.startsWith(normVault)
                ? normVault.relativize(normFile).toString().replace('\\', '/')
                : normFile.getFileName().toString();
        return brain.upsertBySourceRef(title, body, "note", "filed", BrainModels.TRUST_SYNCED, tags, "obsidian:" + rel);
    }

    public static VaultExportResult exportEntryToVault(BrainEntry entry, Path vaultDir) throws IOException {
        if (vaultDir == null) {
            throw new IllegalArgumentException("vaultDir is required");
        }
        Files.createDirectories(vaultDir);
        String slug = entry.title().toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (slug.isBlank()) {
            slug = entry.id();
        }
        Path out = vaultDir.resolve(slug + ".md");
        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("kronicle_id: ").append(entry.id()).append("\n");
        sb.append("kind: ").append(entry.kind()).append("\n");
        sb.append("status: ").append(entry.status()).append("\n");
        sb.append("trust: ").append(entry.effectiveTrustLevel()).append("\n");
        sb.append("created: ").append(entry.createdAt()).append("\n");
        if (!entry.tags().isEmpty()) {
            sb.append("tags: [").append(String.join(", ", entry.tags())).append("]\n");
        }
        sb.append("---\n\n");
        sb.append("# ").append(entry.title()).append("\n\n");
        sb.append(entry.content()).append("\n");
        if (!entry.transcriptSegments().isEmpty()) {
            sb.append("\n## Transcript Timestamps\n\n");
            for (var seg : entry.transcriptSegments()) {
                sb.append("- `").append(PersonalBrainService.formatTimestamp(seg.startSeconds()))
                        .append(" - ").append(PersonalBrainService.formatTimestamp(seg.endSeconds()))
                        .append("` ").append(seg.text()).append("\n");
            }
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        return new VaultExportResult(out.toAbsolutePath().normalize().toString(), entry.id(), entry.title());
    }

    static List<String> extractWikilinks(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) return List.of();
        Matcher m = WIKILINK.matcher(text);
        while (m.find()) {
            String target = m.group(1).trim();
            if (!target.isEmpty()) out.add(target);
        }
        return List.copyOf(out);
    }

    static List<String> extractTags(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) return List.of();
        Matcher m = HASHTAG.matcher(text);
        while (m.find()) {
            out.add(m.group(1).toLowerCase());
        }
        return List.copyOf(out);
    }

    private static String stripExtension(String fileName) {
        int idx = fileName.lastIndexOf('.');
        return idx > 0 ? fileName.substring(0, idx) : fileName;
    }

    private static String stripFrontmatter(String raw) {
        if (raw == null || !raw.startsWith("---\n")) {
            return raw == null ? "" : raw;
        }
        int end = raw.indexOf("\n---\n", 4);
        return end > 0 ? raw.substring(end + 5).trim() : raw;
    }
}
