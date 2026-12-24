package com.hbr.planner.server.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SqliteStorageProperties.class)
public class SqliteStorageConfiguration {

    @Bean(destroyMethod = "close")
    public DataSource dataSource(SqliteStorageProperties properties) throws IOException {
        String sqlitePath = properties.sqlitePath().trim();
        if (!":memory:".equals(sqlitePath) && !sqlitePath.startsWith("file:")) {
            Path resolved = Path.of(sqlitePath).toAbsolutePath().normalize();
            Path parent = resolved.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            sqlitePath = resolved.toString();
        }

        HikariConfig config = new HikariConfig();
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + sqlitePath);
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setPoolName("hbr-sqlite-pool");
        return new HikariDataSource(config);
    }
}
