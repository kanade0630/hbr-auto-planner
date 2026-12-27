package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatusCatalogAndFixturesTest {

    @Test
    void compiledFixturesLoadAndExposeCatalog() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();

        assertNotNull(data);
        assertTrue(data.specialStatuses().size() > 0);
        assertEquals(data.specialStatuses().size(), catalog.size());
        assertEquals(data.battleConfig().initialSp(), 1);
    }

    @Test
    void catalogQueriesByIdLabelTypeAndUnknowns() {
        SpecialStatusIr first = new SpecialStatusIr(
                1, 10, "状态一", "buff", "positive", "attack", "once", false, false,
                false, false, false, true);
        SpecialStatusIr second = new SpecialStatusIr(
                2, 11, "状态二", "buff", "positive", "attack", "infinity", false, false,
                false, false, false, false);
        StatusCatalog catalog = StatusCatalog.from(List.of(first, second));

        assertEquals(first, catalog.findById(1).orElseThrow());
        assertEquals(first, catalog.findByLabel("状态一").orElseThrow());
        assertEquals(2, catalog.findByType("buff").size());
        assertTrue(catalog.findByType("missing").isEmpty());
        assertEquals("once", catalog.limitCategory(1));
        assertEquals("", catalog.limitCategory("missing"));
        assertTrue(catalog.forcedOne(1));
        assertFalse(catalog.forcedOne("missing"));
    }

    @Test
    void enemySetupMapsCompiledEnemyData() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledEnemy enemy = data.enemies().getFirst();
        EnemySetup setup = EnemySetup.fromCompiled(enemy);

        assertEquals(enemy.label(), setup.label());
        assertEquals(enemy.baseParam().paramBorder(), setup.paramBorder());
        assertEquals(enemy.baseParam().atkRate(), setup.atkRate());
        double expectedBaseBreak = enemy.baseParam().initialDestructionRate() <= 0
                ? 1.0 : enemy.baseParam().initialDestructionRate() / 100.0;
        double expectedMaxBreak = enemy.baseParam().maxDestructionRate() <= 0
                ? 0.0 : enemy.baseParam().maxDestructionRate() / 100.0;
        assertEquals(expectedBaseBreak, setup.baseBreakRate());
        assertEquals(expectedMaxBreak, setup.maxBreakRate());
        assertEquals(enemy.dpBars().size(), setup.totalDpBars());
        assertEquals(enemy.hpBars().size(), setup.totalHpBars());
        assertNotNull(setup.resistances());
    }
}
