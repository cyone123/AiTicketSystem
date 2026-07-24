package com.smartticket.ai.config;

import com.smartticket.properties.EmbeddingStoreProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RagConfigurationPgVectorDataSourceTest {

    @Test
    void createsDedicatedPooledDataSourceWithBatchRewriteEnabled() {
        EmbeddingStoreProperties properties = new EmbeddingStoreProperties();
        properties.setHost("localhost");
        properties.setPort(5432);
        properties.setDatabase("rag");
        properties.setUser("rag-user");
        properties.setPassword("test-password");
        properties.setMaximumPoolSize(6);
        properties.setMinimumIdle(0);

        RagConfiguration configuration = new RagConfiguration();
        ReflectionTestUtils.setField(configuration, "storeProperties", properties);

        try (PgVectorDataSourceHolder holder = configuration.pgVectorDataSource()) {
            HikariDataSource dataSource = holder.hikariDataSource();
            assertEquals("pgvector-pool", dataSource.getPoolName());
            assertEquals("jdbc:postgresql://localhost:5432/rag", dataSource.getJdbcUrl());
            assertEquals(6, dataSource.getMaximumPoolSize());
            assertEquals(0, dataSource.getMinimumIdle());
            assertEquals("true", dataSource.getDataSourceProperties().getProperty("reWriteBatchedInserts"));
        }
    }
}
