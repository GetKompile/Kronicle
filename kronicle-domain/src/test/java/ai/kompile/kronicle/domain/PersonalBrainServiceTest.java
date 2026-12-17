package ai.kompile.kronicle.domain;

import ai.kompile.kronicle.domain.BrainModels.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PersonalBrainServiceTest {

    @Test
    void captureDailyVoiceGardenAndRecallEndToEnd(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp);

        BrainEntry note = brain.captureNote(
                "Sourdough Hydration Notes",
                "Tried 78% hydration with whole wheat. Check with @Sam on oven temp.\n- [ ] Test 76% hydration cold proof",
                "note", "inbox", List.of("sourdough", "baking"), "manual");
        assertTrue(Files.isRegularFile(tmp.resolve(note.markdownPath())));
        assertTrue(note.people().contains("Sam"));

        BrainEntry voice = brain.transcribeAudioEntry(
                "Bakery Walk Voice Memo",
                "walk.m4a",
                null,
                List.of(new TranscriptSegment(0.0, 12.0, "Sourdough hydration at 78% felt slightly wet during shaping.")),
                List.of("sourdough"));
        assertEquals("voice", voice.kind());
        assertEquals(1, voice.transcriptSegments().size());

        BrainEntry daily = brain.appendDailyLog("Baked test loaf referencing [[Sourdough Hydration Notes]]", "2026-12-17", List.of("baking"));
        assertEquals("journal", daily.kind());
        assertFalse(brain.listLinks().isEmpty(), "Wikilink should auto-create a soft graph link");

        GardenReport preview = brain.gardenInbox(false);
        assertEquals(2, preview.inboxCount());
        assertFalse(preview.suggestions().isEmpty());

        GardenReport applied = brain.gardenInbox(true);
        assertTrue(applied.entriesPromoted() >= 2);
        assertEquals(0, brain.buildDashboard().inboxCount());

        BrainAnswer grounded = brain.askPersonalBrain("What did I note about sourdough hydration?", 5);
        assertEquals("GROUNDED", grounded.status());
        assertFalse(grounded.citations().isEmpty());

        BrainAnswer missing = brain.askPersonalBrain("quantum neutrino propulsion specifications", 5);
        assertEquals("NO_RECORD", missing.status());

        List<OpenThread> threads = brain.listOpenThreads();
        assertTrue(threads.stream().anyMatch(t -> t.text().contains("76% hydration")));
    }

    @Test
    void starterNotebooksAndObsidianBridgeRoundTrip(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp.resolve("workspace"));
        var loaded = brain.loadStarterNotebook("voice-and-projects");
        assertEquals(3, loaded.get("entriesLoaded"));

        Path vault = tmp.resolve("obsidian-vault");
        BrainEntry first = brain.listEntries(null, null, null).get(0);
        var exported = ObsidianBrainBridge.exportEntryToVault(first, vault);
        assertTrue(Files.isRegularFile(Path.of(exported.outputFile())));

        PersonalBrainService fresh = new PersonalBrainService(tmp.resolve("workspace-2"));
        var imported = ObsidianBrainBridge.importVaultMarkdown(fresh, vault, 20);
        assertEquals(1, imported.entriesImported());
        assertEquals(BrainModels.TRUST_SYNCED, fresh.listEntries(null, null, null).get(0).effectiveTrustLevel());
    }

    @Test
    void supersedesChainsPromoteLatestCorrectionAndSkipStaleTodos(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp);

        BrainEntry oldPlan = brain.captureNote(
                "Q3 Launch Date",
                "Q3 launch is scheduled for September 1.\n- [ ] Book September 1 press release",
                "note", "filed", List.of("launch"), "manual");

        SupersedeResult sup = brain.supersedeEntry(
                oldPlan.id(),
                null,
                "Q3 Launch Date — Revised",
                "Correction: launch moved to October 12 after partner review.",
                "Partner timeline shift");
        assertEquals("supersedes", sup.link().relation());

        BrainAnswer answer = brain.askPersonalBrain("When is the Q3 launch scheduled for September?", 5);
        assertEquals("GROUNDED", answer.status());
        assertTrue(answer.supersededCount() >= 1);
        assertFalse(answer.citations().isEmpty());
        // Replacement MUST rank first above the superseded entry
        assertEquals(sup.replacementEntry().id(), answer.citations().get(0).entryId());
        assertFalse(answer.citations().get(0).superseded());
        assertTrue(answer.citations().stream().anyMatch(c -> c.entryId().equals(oldPlan.id()) && c.superseded()));

        // Stale TODO from superseded entry is filtered out of open threads
        assertTrue(brain.listOpenThreads().stream().noneMatch(t -> t.entryId().equals(oldPlan.id())));
    }

    @Test
    void trustLabelsProtectAuthorNotesOverExternalClipsAndFts5Rebuilds(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp);
        assertTrue(brain.isFts5Enabled(), "Embedded SQLite FTS5 should be active");

        BrainEntry authorNote = brain.captureNote(
                "Coffee Grinder Calibration",
                "Author verified setting: grind at 18 clicks for pour-over clarity.",
                "note", "filed", List.of("coffee"), "manual");
        BrainEntry extClip = brain.clipSource(
                "Forum Post on Coffee Grinder Calibration",
                "https://example.com/forum/coffee-grinder",
                "Random forum rumor: grind at 40 clicks for pour-over.",
                null,
                List.of("coffee"));

        assertEquals(BrainModels.TRUST_AUTHOR, authorNote.effectiveTrustLevel());
        assertEquals(BrainModels.TRUST_EXTERNAL_CLIP, extClip.effectiveTrustLevel());

        BrainAnswer answer = brain.askPersonalBrain("coffee grinder calibration pour-over setting", 5);
        assertEquals("GROUNDED", answer.status());
        assertEquals(authorNote.id(), answer.citations().get(0).entryId(), "Author note should outrank external clip");
        assertNotNull(answer.trustNotice(), "External clip citation should include an explicit trust notice");
        assertTrue(answer.trustNotice().contains("external_clip"));

        // Delete SQLite index and verify automatic rebuild on reload + Porter stemming
        Path sqliteDb = tmp.resolve("data/kronicle/brain-index.sqlite");
        assertTrue(Files.isRegularFile(sqliteDb));
        Files.delete(sqliteDb);

        PersonalBrainService reloaded = new PersonalBrainService(tmp);
        assertEquals(2, reloaded.buildDashboard().fts5IndexedCount());
        BrainAnswer stemmed = reloaded.askPersonalBrain("calibrating grinders", 5);
        assertEquals("GROUNDED", stemmed.status());
    }

    @Test
    void twoHopSemanticBridgeFindsZeroLexicalOverlapNoteAndExcludesContainerHubs(@TempDir Path tmp) throws Exception {
        PersonalBrainService brain = new PersonalBrainService(tmp);

        BrainEntry a = brain.captureNote(
                "Kyoto Bakery Recommendation",
                "@Kenji recommended visiting [[Kamo River Roasters]] during our autumn trip.",
                "note", "filed", List.of("daily", "voice-memo"), "manual");
        BrainEntry b = brain.captureNote(
                "Kamo River Roasters",
                "Neighborhood cafe near Demachiyanagi station tracked under #project/espresso-guide.",
                "note", "filed", List.of("daily"), "manual");
        BrainEntry c = brain.captureNote(
                "Demachiyanagi Brewing Notes",
                "Uses 93C water temperature and medium-light beans for #project/espresso-guide.",
                "note", "filed", List.of("daily"), "manual");
        // Completely unrelated entry sharing only container hub tags ("daily", "voice-memo")
        BrainEntry unrelated = brain.captureNote(
                "Car Tire Pressure Log",
                "Filled winter tires to 34 PSI before December highway drive.",
                "voice", "filed", List.of("daily", "voice-memo"), "manual");
        // Explicit link from A -> B so 2-hop chain traverses A --mentions--> B --via #project/espresso-guide--> C
        brain.linkEntries(a.id(), b.id(), "mentions", "Wikilink to roaster");

        BrainAnswer answer = brain.askPersonalBrain("Kyoto bakery", 5);
        assertEquals("GROUNDED", answer.status());
        assertTrue(answer.citations().stream().anyMatch(cit -> cit.entryId().equals(b.id())),
                "1-hop bridged note B should be retrieved");
        assertTrue(answer.citations().stream().anyMatch(cit -> cit.entryId().equals(c.id())),
                "2-hop zero-lexical-overlap note C should be retrieved via #project/espresso-guide");
        assertTrue(answer.citations().stream().noneMatch(cit -> cit.entryId().equals(unrelated.id())),
                "Container hub tags (daily, voice-memo) must NOT flood unrelated entries into 2-hop recall");
        assertFalse(answer.graphPaths().isEmpty(), "Relation-first graphPaths should be emitted for bridged hits");
        assertTrue(answer.graphPaths().stream().anyMatch(p -> p.contains("Kamo River Roasters") && p.contains("Demachiyanagi Brewing Notes")),
                "graphPaths should include the 2-hop relation-first trail");
    }

    @Test
    void idempotentObsidianUpsertUnifiedCrawlSyncAutoTranscribeAndUrlClip(@TempDir Path tmp) throws Exception {
        Path audioFile = tmp.resolve("voice-note.wav");
        Files.write(audioFile, new byte[64]);

        PersonalBrainService brain = new PersonalBrainService(
                tmp,
                (ws, audio) -> new PersonalBrainService.AudioTranscription(
                        "Discussed Tokyo itinerary with @Hana.",
                        List.of(new TranscriptSegment(0.0, 4.2, "Discussed Tokyo itinerary with @Hana.")),
                        "openai/whisper-base",
                        "kompile-audio"),
                uri -> new PersonalBrainService.FetchedWebClip(
                        "Local-First Software Essay",
                        "Local-first software keeps your data on your own device."));

        // 1. Auto-transcription works from audioPath alone without pre-supplied transcriptText
        BrainEntry voice = brain.transcribeAudioEntry("Tokyo Voice Memo", audioFile.toString(), null, null, List.of("travel"));
        assertEquals("voice", voice.kind());
        assertEquals(1, voice.transcriptSegments().size());
        assertTrue(voice.content().contains("Tokyo itinerary"));

        // 2. Live URL clip works from urlOrSource alone; SSRF guard blocks loopback when using default fetcher
        BrainEntry clip = brain.clipSource(null, "https://example.org/local-first", null, "Key philosophy.", List.of("reading"));
        assertEquals("Local-First Software Essay", clip.title());
        assertEquals(BrainModels.TRUST_EXTERNAL_CLIP, clip.effectiveTrustLevel());
        assertTrue(clip.content().contains("Local-first software keeps your data"));
        assertThrows(IllegalArgumentException.class,
                () -> PersonalBrainService.defaultHttpUrlFetch(java.net.URI.create("http://127.0.0.1:8080/secret")));

        // 3. Idempotent Obsidian vault upsert never duplicates on re-sync and updates modified files in place
        Path vault = tmp.resolve("obsidian-vault");
        Files.createDirectories(vault);
        Path noteFile = vault.resolve("Research.md");
        Files.writeString(noteFile, "# Research\nInitial draft #graph");
        var first = ObsidianBrainBridge.importVaultMarkdown(brain, vault, 20);
        assertEquals(1, first.entriesCreated());
        assertEquals(0, first.entriesUpdated());
        String originalId = first.importedEntryIds().get(0);

        var second = ObsidianBrainBridge.importVaultMarkdown(brain, vault, 20);
        assertEquals(0, second.entriesCreated());
        assertEquals(0, second.entriesUpdated());
        assertEquals(1, second.entriesUnchanged());

        Files.writeString(noteFile, "# Research\nUpdated draft with #sqlite insights");
        var third = ObsidianBrainBridge.importVaultMarkdown(brain, vault, 20);
        assertEquals(0, third.entriesCreated());
        assertEquals(1, third.entriesUpdated());
        assertEquals(originalId, third.importedEntryIds().get(0));

        // 4. Unified crawled Markdown ingestion brings synced Gmail/Notion docs into askPersonalBrain
        Path gmailDir = tmp.resolve("data/markdown/gmail");
        Files.createDirectories(gmailDir);
        Files.writeString(gmailDir.resolve("flight-confirmation.md"),
                "Confirmation code XK992 for Haneda arrival on November 12.");
        var crawled = brain.syncCrawledMarkdown();
        assertEquals(1, crawled.created());
        BrainAnswer found = brain.askPersonalBrain("Haneda XK992", 5);
        assertEquals("GROUNDED", found.status());
        assertTrue(found.citations().stream().anyMatch(c -> c.title().equals("flight-confirmation")
                && BrainModels.TRUST_SYNCED.equals(c.trustLevel())));

        // 5. VaultWatchService persists watched folders cleanly
        try (VaultWatchService watch = new VaultWatchService(brain)) {
            List<String> watched = watch.addWatchedFolder(vault);
            assertEquals(1, watched.size());
            assertTrue(Files.isRegularFile(tmp.resolve("config/watch-folders.json")));
        }
    }
}
