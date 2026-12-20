package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** The application starts without a provider key, but cannot run agents. */
@HubTest
@TestPropertySource(properties = "GROQ_API_KEY=")
@ExtendWith(OutputCaptureExtension.class)
class MissingProviderKeyTest {

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void aRunIsRejectedWithAClearError(CapturedOutput output) {
		AgentFixture hub = new AgentFixture(new HubClient(port));

		HttpResponse<String> response = hub.start(hub.agent(""), "Go");

		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(json(response).get("errorCode").asString()).isEqualTo("E022");
		assertThat(json(response).get("message").asString()).isEqualTo("The model provider is not available");
		assertThat(jdbc.queryForObject("select count(*) from agent_run", Long.class)).isZero();
		assertThat(output).doesNotContain("\tat ");
	}

}
