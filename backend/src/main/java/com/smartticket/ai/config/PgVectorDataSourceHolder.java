package com.smartticket.ai.config;

import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;

/**
 * Keeps the PgVector pool out of Spring Boot's primary DataSource candidates.
 */
public final class PgVectorDataSourceHolder implements AutoCloseable {

    private final HikariDataSource dataSource;

    public PgVectorDataSourceHolder(HikariDataSource dataSource) {
        this.dataSource = dataSource;
    }

    public DataSource dataSource() {
        return dataSource;
    }

    HikariDataSource hikariDataSource() {
        return dataSource;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
