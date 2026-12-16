package ai.kompile.kronicle.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PersonalIntegrationCatalogTest {

    @Test
    void listsAllPersonalIntegrationsAndValidatesSyncPlans() {
        var profiles = PersonalIntegrationCatalog.listProfiles();
        assertEquals(7, profiles.size());
        assertTrue(profiles.stream().allMatch(PersonalIntegrationCatalog.IntegrationProfile::enabledByDefault));

        var plan = PersonalIntegrationCatalog.buildSyncPlan("obsidian", "obsidian:personal", true, 50);
        assertTrue(plan.dryRun());
        assertTrue(plan.kompileCommand().contains("--dry-run"));

        assertThrows(IllegalArgumentException.class,
                () -> PersonalIntegrationCatalog.buildSyncPlan("obsidian", "../etc/passwd", true, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PersonalIntegrationCatalog.buildSyncPlan("sap-erp", "erp:sap:prod", true, 10));
    }
}
