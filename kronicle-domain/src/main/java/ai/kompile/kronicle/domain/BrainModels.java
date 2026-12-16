package ai.kompile.kronicle.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Lightweight personal-brain data models for Kronicle.
 * Deliberately avoids rigid schemas/ontologies: entries carry plain text,
 * soft tags, wikilinks, timestamps, and lightweight entity/topic links.
 */
public final class BrainModels {
    private BrainModels() {}

    public record TranscriptSegment(
            double startSeconds,
            double endSeconds,
            String text
    ) {}

    public record BrainEntry(
            String id,
            String kind, // note | voice | clip | journal | meeting | document
            String title,
            String content,
            String status, // inbox | filed
            String markdownPath,
            String sourceRef,
            Instant createdAt,
            Instant updatedAt,
            List<String> tags,
            List<String> wikilinks,
            List<String> people,
            List<String> topics,
            List<String> projects,
            List<TranscriptSegment> transcriptSegments
    ) {}

    public record EntryLink(
            String id,
            String fromEntryId,
            String toEntryId,
            String relation, // mentions | relates_to | follows_up | supersedes | inspired_by
            String note,
            Instant createdAt
    ) {}

    public record OpenThread(
            String entryId,
            String entryTitle,
            String kind, // todo | question | followup
            String text,
            String markdownPath,
            Instant createdAt
    ) {}

    public record GardenSuggestion(
            String kind, // link | merge_candidate | promote_from_inbox | extract_thread
            String entryId,
            String entryTitle,
            String targetEntryId,
            String targetEntryTitle,
            String reason,
            double confidence
    ) {}

    public record GardenReport(
            boolean applied,
            int inboxCount,
            int linksCreated,
            int entriesPromoted,
            List<GardenSuggestion> suggestions,
            List<OpenThread> openThreads
    ) {}

    public record RelatedEntry(
            String entryId,
            String title,
            String kind,
            double score,
            String reason,
            String markdownPath
    ) {}

    public record Citation(
            String entryId,
            String title,
            String kind,
            String markdownPath,
            String timestampLabel,
            String excerpt
    ) {}

    public record BrainAnswer(
            String question,
            String status, // GROUNDED | NO_RECORD
            String summary,
            List<Citation> citations,
            List<String> relatedTopics
    ) {}

    public record TimelineItem(
            String date,
            String entryId,
            String kind,
            String title,
            String preview,
            List<String> tags,
            String markdownPath
    ) {}

    public record PeriodDigest(
            String label,
            String fromDate,
            String toDate,
            int entryCount,
            Map<String, Long> countByKind,
            List<String> topTopics,
            List<OpenThread> openThreads,
            List<TimelineItem> entries
    ) {}

    public record TopicSummary(
            String name,
            String category, // tag | topic | person | project | wikilink
            int mentionCount,
            List<String> entryIds
    ) {}

    public record BrainDashboard(
            String workspaceRoot,
            int totalEntries,
            int inboxCount,
            int linkCount,
            int openThreadCount,
            Map<String, Long> countsByKind,
            List<TimelineItem> recentEntries,
            List<TopicSummary> topTopics,
            List<String> enabledIntegrations
    ) {}
}
