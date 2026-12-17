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

        // Whisper speech + English small/base/large AND multilingual BGE-M3 + flexible vision options
        // (all dimensions null/dynamic rather than hardcoded constants)
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("openai/whisper-base") && m.enabledByDefault()));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("BAAI/bge-small-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("BAAI/bge-base-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("BAAI/bge-large-en-v1.5")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("BAAI/bge-m3")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("ds4sd/SmolDocling-256M-preview")));
        assertTrue(profile.modelPresets().stream().anyMatch(m -> m.modelId().equals("microsoft/Florence-2-base")));
        assertTrue(profile.modelPresets().stream().allMatch(m -> m.dimensions() == null),
                "Model dimensions must be resolved dynamically from model metadata, not hardcoded");

        // Swapping vision/OCR slot persists cleanly into shared kompile model-selections.json
        var swapped = SpinProfileCatalog.selectModelSlot(tmp, "vision-ocr", "ds4sd/SmolDocling-256M-preview");
        assertEquals("ds4sd/SmolDocling-256M-preview", swapped.activeVisionOcrModel());
        assertTrue(java.nio.file.Files.isRegularFile(tmp.resolve("config/model-selections.json")));

        // Component toggles persist cleanly
        var toggled = SpinProfileCatalog.setComponentEnabled(tmp, "step.ENRICHMENT", true);
        assertTrue(toggled.enabled());
        assertTrue(SpinProfileCatalog.loadProfile(tmp).components().stream()
                .anyMatch(c -> c.id().equals("step.ENRICHMENT") && c.enabled()));
    }
}
