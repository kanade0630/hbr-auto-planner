package com.hbr.planner.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModelSmokeTest {

    @Test
    void healthStatusRecordExposesComponents() {
        HealthStatus status = new HealthStatus("UP", "hbr-auto-planner", "25");

        assertEquals("UP", status.status());
        assertEquals("hbr-auto-planner", status.service());
        assertEquals("25", status.javaVersion());
        assertEquals(new HealthStatus("UP", "hbr-auto-planner", "25"), status);
    }

    @Test
    void catalogIndexItemRecordExposesComponents() {
        CatalogIndexItem item = new CatalogIndexItem("s1", "Label", "名前", "名字", "style");

        assertEquals("s1", item.id());
        assertEquals("Label", item.label());
        assertEquals("名前", item.nameJa());
        assertEquals("名字", item.nameZh());
        assertEquals("style", item.category());
    }

    @Test
    void catalogIndexResponseEmptyFactoryReturnsEmptyCollections() {
        CatalogIndexResponse response = CatalogIndexResponse.empty();

        assertNotNull(response.styles());
        assertNotNull(response.skills());
        assertNotNull(response.enemies());
        assertTrue(response.styles().isEmpty());
        assertTrue(response.skills().isEmpty());
        assertTrue(response.enemies().isEmpty());
    }

    @Test
    void catalogIndexResponseNormalizesNullListsToEmpty() {
        CatalogIndexResponse response = new CatalogIndexResponse(null, null, null);

        assertEquals(List.of(), response.styles());
        assertEquals(List.of(), response.skills());
        assertEquals(List.of(), response.enemies());
    }

    @Test
    void catalogIndexResponseCopiesProvidedLists() {
        List<CatalogIndexItem> styles = new ArrayList<>();
        styles.add(new CatalogIndexItem("s1", "Label", "名前", "名字", "style"));

        CatalogIndexResponse response = new CatalogIndexResponse(styles, List.of(), List.of());
        styles.add(new CatalogIndexItem("s2", "Label2", "名前2", "名字2", "style"));

        assertEquals(1, response.styles().size());
        assertEquals("s1", response.styles().getFirst().id());
        assertThrows(UnsupportedOperationException.class, () -> response.styles()
                .add(new CatalogIndexItem("s3", "Label3", "名前3", "名字3", "style")));
    }

    @Test
    void enumsExposeExpectedConstants() {
        assertEquals(2, BattleMode.values().length);
        assertEquals(BattleMode.NORMAL, BattleMode.valueOf("NORMAL"));
        assertEquals(BattleMode.EX, BattleMode.valueOf("EX"));
        assertEquals(3, OptimizationObjective.values().length);
        assertEquals(OptimizationObjective.MAX_SINGLE_BURST,
                OptimizationObjective.valueOf("MAX_SINGLE_BURST"));
        assertEquals(OptimizationObjective.MAX_TOTAL_DAMAGE,
                OptimizationObjective.valueOf("MAX_TOTAL_DAMAGE"));
        assertEquals(OptimizationObjective.MAX_SCORE, OptimizationObjective.valueOf("MAX_SCORE"));
    }
}
