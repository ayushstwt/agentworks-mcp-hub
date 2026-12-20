package com.ayushstwt.mcphub;

import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** All test contexts share one Postgres container, but each gets an empty database of its own. */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
			DockerImageName.parse("postgres:18.7-bookworm"));

	private static final AtomicInteger DATABASES = new AtomicInteger();

	@Bean
	DynamicPropertyRegistrar ownDatabase() throws Exception {
		// Does nothing if it is already running. Testcontainers removes it when the JVM ends.
		POSTGRES.start();
		String name = "test_" + DATABASES.incrementAndGet();
		ExecResult created = POSTGRES.execInContainer("createdb", "-U", POSTGRES.getUsername(), name);
		if (created.getExitCode() != 0) {
			throw new IllegalStateException("Database not created: " + created.getStderr());
		}
		String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":"
				+ POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
		return registry -> {
			registry.add("spring.datasource.url", () -> url);
			registry.add("spring.datasource.username", POSTGRES::getUsername);
			registry.add("spring.datasource.password", POSTGRES::getPassword);
			// Cached contexts keep their connections, and the server allows 100 in total.
			registry.add("spring.datasource.hikari.maximum-pool-size", () -> 6);
		};
	}

}
