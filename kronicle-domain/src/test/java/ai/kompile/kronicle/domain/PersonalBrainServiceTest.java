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
    }
}
