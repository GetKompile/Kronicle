package ai.kompile.kronicle.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SpinProfileCatalogTest {

    @Test
    void defaultsMatchFlexiblePersonalBrainProfile(@TempDir Path tmp) throws Exception {
        var profile = SpinProfileCatalog.loadProfile(tmp);
        assertEquals("kronicle-personal-brain", profile.profileId());
        assertEquals("light-emergent-graph", profile.graphStyle());

        // Coding and enterprise ERP disabled by default; audio/whisper and Obsidian enabled
        assertTrue(profile.components().stream().anyMatch(c -> c.id().equals("audio-loader") && c.enabled()));
        assertTrue(profile.components().stream().anyMatch(c -> c.id().equals("obsidian-vault") && c.enabled()));
        assertTrue(profile.components().stream().anyMatch(c -> c.id().equals("builtin.code") && !c.enabled()));
        assertTrue(profile.components().stream().anyMatch(c -> c.id().equals("erp-11-connectors") && !c.enabled()));

        // Whisper speech + both English small/base/large AND multilingual BGE-M3 + flexible vision options
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("whisper") && m.enabledByDefault()));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("bge-small-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("bge-base-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("bge-large-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("bge-m3")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("smoldocling-256m")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("florence-2-base")));

        // Swapping vision/OCR slot persists cleanly
        var swapped = SpinProfileCatalog.selectModelSlot(tmp, "vision-ocr", "smoldocling-256m");
        assertEquals("smoldocling-256m", swapped.activeVisionOcrModel());

        // Component toggles persist cleanly
        var toggled = SpinProfileCatalog.setComponentEnabled(tmp, "step.ENRICHMENT", true);
        assertTrue(toggled.enabled());
        assertTrue(SpinProfileCatalog.loadProfile(tmp).components().stream()
                .anyMatch(c -> c.id().equals("step.ENRICHMENT") && c.enabled()));
    }
}
