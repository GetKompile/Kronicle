package ai.kompile.kronicle.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Declarative catalog of Kronicle's pre-configured personal knowledge integrations
 * backed by Kompile's zero-secret CredentialStore (/integrations & /#/integrations).
 */
public final class PersonalIntegrationCatalog {
    private PersonalIntegrationCatalog() {}

    public record IntegrationProfile(
            String id,
            String displayName,
            String category, // notes | cloud | messaging | local
            String authMode,
            String sourceRefPattern,
            String setupCommand,
            boolean enabledByDefault,
            boolean supportsBidirectionalSync,
            String highlights
    ) {}

    public record SyncPlan(
            String integrationId,
            String displayName,
            String sourceRef,
            boolean dryRun,
            int maxItems,
            String kompileCommand,
            List<String> steps,
            String securityNote
    ) {}

    public static List<IntegrationProfile> listProfiles() {
        return List.of(
                new IntegrationProfile(
                        "obsidian",
                        "Obsidian Vaults & NoteSync",
                        "notes",
                        "Local vault folder + optional Local REST API token",
                        "obsidian:<vault-name>",
                        "/integrations obsidian set personal path=/path/to/vault watch=true",
                        true,
                        true,
                        "Preserves [[wikilinks]], YAML frontmatter, .canvas, Excalidraw, and Dataview with live file watching."
                ),
                new IntegrationProfile(
                        "notion",
                        "Notion Workspace",
                        "notes",
                        "Browser OAuth or Internal Integration Token",
                        "notion[:<page-or-db-id>]",
                        "/integrations login notion",
                        true,
                        true,
                        "Syncs pages, reading lists, and personal databases through NoteSync."
                ),
                new IntegrationProfile(
                        "google",
                        "Google Workspace (Drive, Gmail, Docs, Calendar)",
                        "cloud",
                        "Browser OAuth (read-only scopes, multi-account)",
                        "gdrive:folder:<id> | gmail:label:inbox | gdocs | google-workspace",
                        "/integrations login google",
                        true,
                        false,
                        "Pulls reference docs, emails, and calendar context without exposing secrets to agents."
                ),
                new IntegrationProfile(
                        "email",
                        "Email (IMAP / POP3)",
                        "messaging",
                        "Local app password (shared with Channels)",
                        "email:<user>@<host>",
                        "/integrations token email",
                        true,
                        false,
                        "Indexes newsletters, receipts, and notes-to-self from any IMAP mailbox."
                ),
                new IntegrationProfile(
                        "slack",
                        "Slack Channels & Saved Threads",
                        "messaging",
                        "Browser OAuth or Bot Token (shared with Channels)",
                        "slack:<channel>",
                        "/integrations token slack",
                        true,
                        false,
                        "Captures personal DM scratchpads, research channels, and saved decisions."
                ),
                new IntegrationProfile(
                        "discord",
                        "Discord Servers & Personal Capture Channels",
                        "messaging",
                        "Static Bot Token (shared with Channels)",
                        "discord:<guildId>[/<channelIds>]",
                        "/integrations token discord",
                        true,
                        false,
                        "Pulls notes and links dropped into private Discord servers or study channels."
                ),
                new IntegrationProfile(
                        "web-and-markdown",
                        "Web Clips & Local Markdown Folders",
                        "local",
                        "No credentials required",
                        "file:<folder-or-url>",
                        "kronicle capture / kronicle sync",
                        true,
                        true,
                        "Plain Markdown, text, PDFs, audio recordings, and web article clips stored directly on disk."
                )
        );
    }

    public static Optional<IntegrationProfile> findProfile(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        return listProfiles().stream().filter(p -> p.id().equals(norm)).findFirst();
    }

    public static SyncPlan buildSyncPlan(String integrationId, String sourceRef, boolean dryRun, int maxItems) {
        IntegrationProfile profile = findProfile(integrationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown Kronicle integration: " + integrationId + ". Supported: obsidian, notion, google, email, slack, discord, web-and-markdown"));
        String resolvedRef = (sourceRef == null || sourceRef.isBlank()) ? profile.sourceRefPattern() : sourceRef.trim();
        if (resolvedRef.contains("..") || resolvedRef.contains("\n") || resolvedRef.contains("\r")) {
            throw new IllegalArgumentException("Invalid sourceRef: path traversal and control characters are rejected");
        }
        int boundedItems = Math.max(1, Math.min(maxItems <= 0 ? 25 : maxItems, 500));
        String mode = dryRun ? "--dry-run" : "--apply";
        String cmd = switch (profile.id()) {
            case "obsidian" -> "kompile integrations obsidian sync " + resolvedRef + " " + mode;
            case "web-and-markdown" -> "kronicle crawl " + resolvedRef;
            default -> "kompile sources sync " + resolvedRef + " --limit " + boundedItems + " " + mode;
        };
        List<String> steps = dryRun
                ? List.of("VERIFY_CREDENTIALS", "PREVIEW_ITEMS", "DIFF_EXISTING_ENTRIES")
                : List.of("VERIFY_CREDENTIALS", "FETCH_ITEMS", "WRITE_MARKDOWN_COPIES", "UPDATE_LOCAL_GRAPH");
        return new SyncPlan(
                profile.id(),
                profile.displayName(),
                resolvedRef,
                dryRun,
                boundedItems,
                cmd,
                steps,
                "Credentials live only in your local CredentialStore (~/.kronicle/auth.json) and are never passed through LLM tool arguments."
        );
    }

    public static Map<String, Object> summaryMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", listProfiles().size());
        out.put("zeroSecretModel", true);
        out.put("profiles", listProfiles());
        return out;
    }
}
