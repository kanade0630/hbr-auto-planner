package com.hbr.planner.pipeline.compile;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.AuditReportIr;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.ObjectWriter;

/** 将编译结果写为 17 个稳定命名的 JSON 文件。 */
public final class CompiledDataWriter {

    public void write(Path outDir, CompiledMasterData data, CatalogIndexResponse index,
            CompiledManifest manifest) throws IOException {
        Files.createDirectories(outDir);
        writePretty(outDir.resolve("manifest.json"), manifest);
        writeCompact(outDir.resolve("battle_config.json"), data.battleConfig());
        writeCompact(outDir.resolve("special_statuses.json"), data.specialStatuses());
        writeCompact(outDir.resolve("role_abilities.json"), data.roleAbilities());
        writeCompact(outDir.resolve("characters.json"), data.characters());
        writeCompact(outDir.resolve("styles.json"), data.styles());
        writeCompact(outDir.resolve("skills.json"), data.skills());
        writeCompact(outDir.resolve("passives.json"), data.passives());
        writeCompact(outDir.resolve("latent_abilities.json"), data.latentAbilities());
        writeCompact(outDir.resolve("support_skills.json"), data.supportSkills());
        writeCompact(outDir.resolve("accessories.json"), data.accessories());
        writeCompact(outDir.resolve("boosters.json"), data.boosters());
        writeCompact(outDir.resolve("chips.json"), data.chips());
        writeCompact(outDir.resolve("enemies.json"), data.enemies());
        writeCompact(outDir.resolve("score_attack.json"), data.scoreAttacks());
        writeCompact(outDir.resolve("catalog_index.json"), index);
        writePretty(outDir.resolve("audit_report.json"), data.auditReport());
    }

    private static void writeCompact(Path path, Object value) throws IOException {
        Files.writeString(path, JsonSupport.MAPPER.writeValueAsString(value));
    }

    private static void writePretty(Path path, Object value) throws IOException {
        ObjectWriter writer = JsonSupport.MAPPER.writerWithDefaultPrettyPrinter();
        Files.writeString(path, writer.writeValueAsString(value));
    }
}
