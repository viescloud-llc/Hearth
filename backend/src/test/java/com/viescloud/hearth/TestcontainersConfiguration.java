package com.viescloud.hearth;

import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a throwaway PostgreSQL for tests. Set {@code HEARTH_TEST_EXTERNAL_DB=true} to use the database
 * described by the {@code HEARTH_DB_*} variables instead, for build environments without Docker access.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** One container for the whole test run, however many application contexts are started. */
	private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
			DockerImageName.parse("postgres:17-alpine"))
		.withStartupTimeout(Duration.ofMinutes(5));

	@Bean
	@ServiceConnection
	@ConditionalOnProperty(name = "hearth.test.external-db", havingValue = "false", matchIfMissing = true)
	PostgreSQLContainer postgresContainer() {
		return POSTGRES;
	}

}
