package ai.kompile.kronicle.domain;

import ai.kompile.kronicle.domain.BrainModels.TranscriptSegment;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Built-in starter personal notebooks so users can test Kronicle capture,
 * Whisper transcript recall, soft links, timelines, and inbox gardening in under 2 minutes.
 */
public final class StarterNotebooks {
    private StarterNotebooks() {}

    public record StarterEntrySpec(
            String kind,
            String title,
            String status,
            String sourceRef,
            String content,
            List<String> tags,
            List<TranscriptSegment> segments
    ) {}

    public record StarterNotebook(
            String id,
            String displayName,
            String description,
            List<StarterEntrySpec> entries
    ) {}

    public record NotebookSummary(
            String id,
            String displayName,
            String description,
            int entryCount
    ) {}

    public static List<StarterNotebook> allNotebooks() {
        return List.of(
                new StarterNotebook(
                        "reading-and-research",
                        "Reading, Book Highlights & Research Notes",
                        "Demonstrates soft wikilinks, evolving opinions across weeks, clipped quotes, and open research questions without any formal schema.",
                        List.of(
                                new StarterEntrySpec(
                                        "clip",
                                        "Local-First Software Principles",
                                        "filed",
                                        "https://www.inkandswitch.com/local-first/",
                                        "Seven ideals for local-first apps: fast response, multi-device sync, offline work, long-term ownership. Connects directly to [[Personal Brain Architecture]] and [[Markdown Portability]].\n\n- [ ] Compare sync latency between plain Markdown vaults and local graph indexes.",
                                        List.of("local-first", "reading", "software"),
                                        List.of()
                                ),
                                new StarterEntrySpec(
                                        "note",
                                        "Personal Brain Architecture",
                                        "filed",
                                        "manual",
                                        "Why heavy ontologies slow down personal note-taking: if I have to pick 4 categories before saving a quote, I stop writing things down. Keep capture flat, rely on [[Local-First Software Principles]], soft #tags, and periodic gardening.\n\nOpen question: How often should background gardening prompt me about duplicate notes?",
                                        List.of("pkm", "local-first", "architecture"),
                                        List.of()
                                ),
                                new StarterEntrySpec(
                                        "note",
                                        "Sourdough Hydration Experiment #3",
                                        "inbox",
                                        "manual",
                                        "Bumped hydration from 72% to 78% using 20% whole wheat. Crumb opened up noticeably after an extra 30-minute autolyse. Remember to check with @Sam about his Dutch oven preheat temperature next weekend.\n\n- [ ] Try 76% hydration with cold proof overnight.",
                                        List.of("baking", "sourdough", "experiments"),
                                        List.of()
                                )
                        )
                ),
                new StarterNotebook(
                        "voice-and-projects",
                        "Voice Memos, Meeting Recalls & Weekly Projects",
                        "Demonstrates Whisper-style timestamped voice memos, daily chronicle bullets, inbox triage, and open follow-ups linked to people and projects.",
                        List.of(
                                new StarterEntrySpec(
                                        "voice",
                                        "Morning Walk Voice Memo — Home Solar Notes",
                                        "inbox",
                                        "voice-2026-12-10-walk.m4a",
                                        "Quick thought while walking: before picking a solar installer, compare battery backup capacity against winter evening usage. @Alex recommended getting three quotes with panel degradation warranties included.\n\n- [ ] Ask @Alex for the spreadsheet of his installer quotes.",
                                        List.of("home-solar", "voice-memo", "home-projects"),
                                        List.of(
                                                new TranscriptSegment(0.0, 14.5, "Quick thought while walking: before picking a solar installer, compare battery backup capacity against winter evening usage."),
                                                new TranscriptSegment(14.5, 29.0, "Alex recommended getting three quotes with panel degradation warranties included.")
                                        )
                                ),
                                new StarterEntrySpec(
                                        "meeting",
                                        "Tuesday Call with Alex — Solar & Heat Pump Tradeoffs",
                                        "filed",
                                        "meeting-alex-2026-12-12.wav",
                                        "Reviewed [[Morning Walk Voice Memo — Home Solar Notes]]. @Alex shared that sizing the inverter for future EV charging saved him a panel upgrade later. Project: #project/home-energy.\n\nFollow-up: confirm utility net-metering cutoff date before March.",
                                        List.of("home-solar", "meeting", "home-projects"),
                                        List.of(
                                                new TranscriptSegment(0.0, 18.0, "Sizing the inverter for future EV charging saved a full electrical panel upgrade later."),
                                                new TranscriptSegment(18.0, 34.0, "Follow-up: confirm utility net-metering cutoff date before March.")
                                        )
                                ),
                                new StarterEntrySpec(
                                        "journal",
                                        "Weekly Reflection — Capturing Before Forgetting",
                                        "filed",
                                        "daily-chronicle",
                                        "Recording 30-second voice memos right after conversations works way better than trying to reconstruct notes Friday evening. Linking [[Tuesday Call with Alex — Solar & Heat Pump Tradeoffs]] surfaced the net-metering deadline automatically.",
                                        List.of("reflection", "workflow", "home-solar"),
                                        List.of()
                                )
                        )
                )
        );
    }

    public static List<NotebookSummary> listSummaries() {
        return allNotebooks().stream()
                .map(n -> new NotebookSummary(n.id(), n.displayName(), n.description(), n.entries().size()))
                .toList();
    }

    public static Optional<StarterNotebook> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        return allNotebooks().stream().filter(n -> n.id().equals(norm)).findFirst();
    }
}
