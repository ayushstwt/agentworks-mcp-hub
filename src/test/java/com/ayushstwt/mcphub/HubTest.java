package com.ayushstwt.mcphub;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Starts the whole application on a random port with a Postgres container. Every setting is given
 * here, because these values win over a local .env file and over variables set in the shell.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"POSTGRES_HOST=unused", "POSTGRES_PORT=1", "POSTGRES_DB=unused", "POSTGRES_USER=unused",
		"POSTGRES_PASSWORD=unused",
		"mcphub.admin-api-key=" + HubTest.ADMIN_KEY, "mcphub.secret-key=" + HubTest.SECRET_KEY,
		"mcphub.docs.public=false", "mcphub.cors.allowed-origins=",
		"mcphub.registry.strict=false", "mcphub.registry.allowed-hosts=127.0.0.1",
		"mcphub.registry.connect-timeout=2s", "mcphub.registry.read-timeout=3s",
		"mcphub.registry.discovery-timeout=5s", "mcphub.registry.max-tool-pages=3",
		"mcphub.registry.max-tools-per-server=10", "mcphub.registry.max-response-size=1MB",
		"mcphub.registry.max-description-length=200" })
@interface HubTest {

	String ADMIN_KEY = "dummy-admin-key-for-tests-0123456789";

	/** Base64 of "0123456789abcdef0123456789abcdef". */
	String SECRET_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

}
