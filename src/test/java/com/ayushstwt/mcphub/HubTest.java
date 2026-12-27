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
		"mcphub.registry.connect-timeout=5s", "mcphub.registry.read-timeout=10s",
		"mcphub.registry.discovery-timeout=15s", "mcphub.registry.read-retries=1", "mcphub.registry.max-tool-pages=3",
		"mcphub.registry.max-tools-per-server=10", "mcphub.registry.max-response-size=1MB",
		"mcphub.registry.max-description-length=200",
		"mcphub.runs.max-steps=5", "mcphub.runs.max-tool-calls=6", "mcphub.runs.timeout=20s",
		"mcphub.runs.max-concurrent=4", "mcphub.runs.max-tool-result-chars=300", "mcphub.runs.max-message-chars=200",
		"mcphub.runs.store-content=true", "mcphub.runs.stale-after=15m",
		"mcphub.runs.tool-timeout=10s", "mcphub.runs.sweep-interval=1h",
		"mcphub.approvals.expiry=5m", "mcphub.approvals.max-pending=100",
		"mcphub.approvals.max-pending-per-agent=3", "mcphub.approvals.max-arguments-chars=200",
		"mcphub.approvals.max-state-chars=100000",
		// Tests start the sweeps themselves.
		"mcphub.approvals.sweep-interval=1h",
		"mcphub.analytics.max-range-days=31", "mcphub.analytics.query-timeout=3s",
		"mcphub.retention.runs-days=0", "mcphub.retention.batch-size=200", "mcphub.retention.sweep-interval=1h",
		"mcphub.retention.max-time-per-sweep=30s",
		"GROQ_API_KEY=" + HubTest.PROVIDER_KEY, "GROQ_MODEL=dummy-model",
		// Nothing listens there, so no test can reach the real provider.
		"spring.ai.openai.base-url=http://127.0.0.1:1/v1" })
public @interface HubTest {

	String ADMIN_KEY = "dummy-admin-key-for-tests-0123456789";

	String PROVIDER_KEY = "dummy-provider-key-0123456789";

	/** Base64 of "0123456789abcdef0123456789abcdef". */
	String SECRET_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

}
