package com.hbr.planner.server.storage;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class SqliteSchemaInitializer implements InitializingBean {

    private final JdbcClient jdbcClient;

    public SqliteSchemaInitializer(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void afterPropertiesSet() {
        jdbcClient.sql("PRAGMA foreign_keys = ON").update();

        jdbcClient.sql("""
                        CREATE TABLE IF NOT EXISTS presets (
                            id TEXT PRIMARY KEY,
                            name TEXT NOT NULL,
                            payload_json TEXT NOT NULL,
                            created_at TEXT NOT NULL,
                            updated_at TEXT NOT NULL
                        )
                        """)
                .update();

        jdbcClient.sql("""
                        CREATE TABLE IF NOT EXISTS rotations (
                            id TEXT PRIMARY KEY,
                            preset_id TEXT,
                            title TEXT NOT NULL,
                            payload_json TEXT NOT NULL,
                            created_at TEXT NOT NULL,
                            updated_at TEXT NOT NULL
                        )
                        """)
                .update();

        jdbcClient.sql("""
                        CREATE TABLE IF NOT EXISTS shares (
                            code TEXT PRIMARY KEY,
                            rotation_id TEXT,
                            payload_json TEXT NOT NULL,
                            created_at TEXT NOT NULL,
                            expires_at TEXT
                        )
                        """)
                .update();
    }
}
