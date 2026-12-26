package com.hbr.planner.server.data;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 母版数据路径配置。 */
@ConfigurationProperties(prefix = "hbr.data")
public record MasterDataProperties(String compiledDir) {

    /** 未配置或为空白时使用默认目录。 */
    public String resolvedCompiledDir() {
        return compiledDir == null || compiledDir.isBlank() ? "../data/compiled" : compiledDir.trim();
    }
}
