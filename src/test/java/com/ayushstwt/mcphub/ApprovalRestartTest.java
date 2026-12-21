package com.ayushstwt.mcphub;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.ayushstwt.mcphub.AgentFixture.pending;
import static com.ayushstwt.mcphub.AgentFixture.uniqueSlug;
import static com.ayushstwt.mcphub.ScriptedModelClient.calls;
import static com.ayushstwt.mcphub.ScriptedModelClient.lastResults;
import static com.ayushstwt.mcphub.ScriptedModelClient.text;
import static org.assertj.core.api.Assertions.assertThat;

/** Stops the application while a run is paused and starts it again with the same database. */
@HubTest
@Import(ScriptedModelClient.Config.class)
class ApprovalRestartTest {

	/** Only provides the database and the settings. */
	@Autowired
	private Environment environment;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void aPausedRunSurvivesARestart() throws Exception {
		try (TestMcpServer remote = new TestMcpServer(null)) {
			remote.addTool("mail", "Sends a mail", null, arguments -> "sent");
			String slug = uniqueSlug("restart");
			JsonNode decidedLater;
			JsonNode decidedBefore;
			try (ConfigurableApplicationContext first = start()) {
				AgentFixture hub = hub(first);
				long agent = hub.agentWithLevels(hub.register(slug, remote, null), "mail", "SENSITIVE");
				ScriptedModelClient model = first.getBean(ScriptedModelClient.class);
				model.then(calls(slug + ".mail", "{\"n\":1}"));
				decidedLater = hub.run(agent, "Go");
				model.then(calls(slug + ".mail", "{\"n\":2}"));
				decidedBefore = hub.run(agent, "Go");
				assertThat(remote.calls()).isEmpty();
			}
			// As if the application had stopped between the decision and the resume.
			jdbc.update("update approval_request set status = 'APPROVED', decided_by = 'admin', decided_at = now() "
					+ "where run_id = ?", decidedBefore.get("id").asLong());

			try (ConfigurableApplicationContext second = start()) {
				AgentFixture hub = hub(second);
				assertThat(hub.awaitEnd(decidedBefore.get("id").asLong()).get("status").asString())
					.as("found at startup")
					.isEqualTo("COMPLETED");
				second.getBean(ScriptedModelClient.class).then(prompt -> {
					assertThat(lastResults(prompt)).containsEntry(slug + ".mail", "sent");
					return text("Sent after the restart.");
				});

				assertThat(hub.decide(pending(decidedLater).getFirst(), "APPROVE").statusCode()).isEqualTo(200);

				JsonNode run = hub.awaitEnd(decidedLater.get("id").asLong());
				assertThat(run.get("status").asString()).isEqualTo("COMPLETED");
				assertThat(run.get("finalAnswer").asString()).isEqualTo("Sent after the restart.");
			}
			assertThat(remote.calls()).containsExactly("mail{n=2}", "mail{n=1}");
			assertThat(jdbc.queryForObject("select count(*) from agent_run_state", Integer.class)).isZero();
		}
	}

	private ConfigurableApplicationContext start() {
		String[] names = { "spring.datasource.url", "spring.datasource.username", "spring.datasource.password",
				"mcphub.admin-api-key", "mcphub.secret-key", "mcphub.registry.allowed-hosts", "GROQ_API_KEY",
				"GROQ_MODEL", "spring.ai.openai.base-url" };
		String[] arguments = new String[names.length + 2];
		for (int i = 0; i < names.length; i++) {
			arguments[i] = "--" + names[i] + "=" + environment.getProperty(names[i]);
		}
		arguments[names.length] = "--server.port=0";
		arguments[names.length + 1] = "--spring.docker.compose.enabled=false";
		return new SpringApplicationBuilder(McpHubApplication.class, ScriptedModelClient.Config.class).run(arguments);
	}

	private static AgentFixture hub(ConfigurableApplicationContext application) {
		return new AgentFixture(
				new HubClient(application.getEnvironment().getRequiredProperty("local.server.port", Integer.class)));
	}

}
