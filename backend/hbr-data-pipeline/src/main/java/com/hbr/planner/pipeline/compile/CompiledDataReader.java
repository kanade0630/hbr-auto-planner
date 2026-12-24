package com.hbr.planner.pipeline.compile;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.AuditReportIr;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledBooster;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledChip;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.MasterVersionInfo;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.core.type.TypeReference;

/** 中文注释。 */
public final class CompiledDataReader {

    public CompiledMasterData readAll(Path compiledDir) throws IOException {
        return read(compiledDir).masterData();
    }

    public ReadResult read(Path compiledDir) throws IOException {
        CompiledManifest manifest = readValue(compiledDir.resolve("manifest.json"),
                new TypeReference<CompiledManifest>() { });
        MasterVersionInfo version = manifest.versionInfo();
        AuditReportIr audit = readValue(compiledDir.resolve("audit_report.json"),
                new TypeReference<AuditReportIr>() { });
        CompiledMasterData data = new CompiledMasterData(
                version,
                readValue(compiledDir.resolve("battle_config.json"), new TypeReference<BattleConfigIr>() { }),
                readList(compiledDir.resolve("special_statuses.json"), new TypeReference<List<SpecialStatusIr>>() { }),
                readList(compiledDir.resolve("role_abilities.json"), new TypeReference<List<RoleAbilityIr>>() { }),
                readList(compiledDir.resolve("characters.json"), new TypeReference<List<CompiledCharacter>>() { }),
                readList(compiledDir.resolve("styles.json"), new TypeReference<List<CompiledStyle>>() { }),
                readList(compiledDir.resolve("skills.json"), new TypeReference<List<CompiledSkill>>() { }),
                readList(compiledDir.resolve("passives.json"), new TypeReference<List<CompiledPassive>>() { }),
                readList(compiledDir.resolve("latent_abilities.json"),
                        new TypeReference<List<CompiledLatentAbility>>() { }),
                readList(compiledDir.resolve("support_skills.json"),
                        new TypeReference<List<CompiledSupportSkill>>() { }),
                readList(compiledDir.resolve("accessories.json"),
                        new TypeReference<List<CompiledAccessory>>() { }),
                readList(compiledDir.resolve("boosters.json"), new TypeReference<List<CompiledBooster>>() { }),
                readList(compiledDir.resolve("chips.json"), new TypeReference<List<CompiledChip>>() { }),
                readList(compiledDir.resolve("enemies.json"), new TypeReference<List<CompiledEnemy>>() { }),
                readList(compiledDir.resolve("score_attack.json"),
                        new TypeReference<List<CompiledScoreAttack>>() { }),
                audit);
        CatalogIndexResponse index = readValue(compiledDir.resolve("catalog_index.json"),
                new TypeReference<CatalogIndexResponse>() { });
        return new ReadResult(data, manifest, index);
    }

    private static <T> T readValue(Path path, TypeReference<T> type) throws IOException {
        return JsonSupport.MAPPER.readValue(Files.readAllBytes(path), type);
    }

    private static <T> T readList(Path path, TypeReference<T> type) throws IOException {
        return readValue(path, type);
    }

/** 中文注释。 */
    public record ReadResult(
            CompiledMasterData masterData, CompiledManifest manifest, CatalogIndexResponse catalogIndex) {

        public ReadResult(CompiledMasterData masterData) {
            this(masterData, null, null);
        }
    }
}
