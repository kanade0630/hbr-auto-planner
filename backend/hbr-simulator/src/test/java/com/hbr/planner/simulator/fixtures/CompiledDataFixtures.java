package com.hbr.planner.simulator.fixtures;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.pipeline.compile.CompiledDataReader;
import com.hbr.planner.simulator.StatusCatalog;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 编译数据测试夹具。 */
public final class CompiledDataFixtures {

    private static volatile CompiledMasterData cachedData;
    private static volatile StatusCatalog cachedCatalog;

    private CompiledDataFixtures() {
    }

    /** 加载并缓存编译数据。 */
    public static CompiledMasterData load() {
        CompiledMasterData data = cachedData;
        if (data == null) {
            synchronized (CompiledDataFixtures.class) {
                data = cachedData;
                if (data == null) {
                    data = readData();
                    cachedData = data;
                }
            }
        }
        return data;
    }

    /** 加载并缓存状态目录。 */
    public static StatusCatalog statusCatalog() {
        StatusCatalog catalog = cachedCatalog;
        if (catalog == null) {
            synchronized (CompiledDataFixtures.class) {
                catalog = cachedCatalog;
                if (catalog == null) {
                    catalog = StatusCatalog.from(load().specialStatuses());
                    cachedCatalog = catalog;
                }
            }
        }
        return catalog;
    }

    private static CompiledMasterData readData() {
        Path moduleCompiled = Path.of("../../data/compiled").normalize();
        Path rootCompiled = Path.of("data/compiled").normalize();
        Path compiled = Files.isDirectory(moduleCompiled) ? moduleCompiled : rootCompiled;
        try {
            return new CompiledDataReader().readAll(compiled);
        } catch (IOException exception) {
            throw new UncheckedIOException("读取编译数据失败: " + compiled, exception);
        }
    }
}
