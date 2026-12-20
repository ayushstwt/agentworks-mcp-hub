package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** That the docs are off by default is covered by the integration test. */
@HubTest
@TestPropertySource(properties = "mcphub.docs.public=true")
class OpenApiDocsTest {

	@LocalServerPort
	private int port;

	@Test
	void describesTheApi() {
		HttpResponse<String> response = new HubClient(port).send("GET", "/v3/api-docs", null, null);

		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode docs = HubClient.json(response);
		JsonNode scheme = docs.at("/components/securitySchemes/adminKey");
		assertThat(scheme.path("name").asString()).isEqualTo("X-Admin-Key");
		assertThat(scheme.path("in").asString()).isEqualTo("header");
		assertThat(docs.path("paths").propertyNames()).contains("/api/v1/mcp-servers", "/api/v1/mcp-servers/{id}",
				"/api/v1/mcp-servers/{id}/refresh", "/api/v1/mcp-servers/{id}/tools", "/api/v1/tools");
		assertThat(docs.at("/paths/~1api~1v1~1mcp-servers/post/responses/201").toString()).contains("example");
		assertThat(docs.at("/components/schemas/CreateMcpServerRequest/properties/slug/example").asString())
			.isEqualTo("weather");
	}

	@Test
	void servesTheUi() {
		HubClient client = new HubClient(port);

		HttpResponse<String> page = client.send("GET", "/swagger-ui/index.html", null, null);

		assertThat(page.statusCode()).isEqualTo(200);
		assertThat(page.body()).contains("swagger-ui");
		assertThat(client.send("GET", "/swagger-ui/swagger-ui-bundle.js", null, null).statusCode()).isEqualTo(200);
		assertThat(client.send("GET", HubClient.SERVERS, null, null).statusCode()).isEqualTo(401);
	}

}
