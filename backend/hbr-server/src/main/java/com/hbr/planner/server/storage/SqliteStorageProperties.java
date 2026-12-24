package com.hbr.planner.server.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "hbr.storage")
public record SqliteStorageProperties(String sqlitePath) {

    public SqliteStorageProperties {
        if (sqlitePath == null || sqlitePath.isBlank()) {
            sqlitePath = "../data/storage/hbr-planner.db";
        }
    }
}
