package com.ayushstwt.mcphub;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts without keys, which is only possible because application-test.yaml switches the checks off. */
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "POSTGRES_HOST=unused", "POSTGRES_PORT=1", "POSTGRES_DB=unused", "POSTGRES_USER=unused",
				"POSTGRES_PASSWORD=unused", "mcphub.admin-api-key=", "mcphub.secret-key=",
				"GROQ_API_KEY=", "GROQ_MODEL=" })
class McpHubApplicationTests {

	@LocalServerPort
	private int port;

	@Autowired
	private ApplicationContext context;

	@Test
	void withoutAnAdminKeyEveryRequestIsRejected() {
		HubClient client = new HubClient(port);

		assertThat(client.send("GET", HubClient.SERVERS, null, null).statusCode()).isEqualTo(401);
		assertThat(client.send("GET", HubClient.SERVERS, null, "").statusCode()).isEqualTo(401);
		assertThat(client.send("GET", HubClient.SERVERS, null, "anything").statusCode()).isEqualTo(401);
		assertThat(client.send("GET", "/actuator/health", null, null).statusCode()).isEqualTo(200);
	}

	@Test
	void thereIsNoDefaultUser() {
		assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
	}

}
