package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.List;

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
				"/api/v1/mcp-servers/{id}/refresh", "/api/v1/mcp-servers/{id}/tools", "/api/v1/tools",
				"/api/v1/tools/{toolId}/risk", "/api/v1/agents", "/api/v1/agents/{id}", "/api/v1/agents/{id}/tools",
				"/api/v1/agents/{id}/runs", "/api/v1/runs/{runId}", "/api/v1/runs/{runId}/cancel",
				"/api/v1/approvals", "/api/v1/approvals/{id}", "/api/v1/approvals/{id}/decision",
				"/api/v1/analytics/summary", "/api/v1/analytics/daily", "/api/v1/analytics/tools",
				"/api/v1/analytics/agents", "/api/v1/retention/preview");
		for (String example : List.of("/paths/~1api~1v1~1agents/post/responses/201",
				"/paths/~1api~1v1~1agents~1{id}~1tools/put/responses/409",
				"/paths/~1api~1v1~1agents~1{id}~1runs/post/responses/201",
				"/paths/~1api~1v1~1runs~1{runId}/get/responses/200",
				"/paths/~1api~1v1~1approvals~1{id}/get/responses/200",
				"/paths/~1api~1v1~1analytics~1summary/get/responses/200",
				"/paths/~1api~1v1~1analytics~1daily/get/responses/200",
				"/paths/~1api~1v1~1analytics~1tools/get/responses/200",
				"/paths/~1api~1v1~1analytics~1agents/get/responses/200",
				"/paths/~1api~1v1~1retention~1preview/get/responses/200",
				"/paths/~1api~1v1~1tools~1{toolId}~1risk/put/responses/200")) {
			assertThat(docs.at(example).toString()).as(example).containsAnyOf("\"example\":{\"status\"", "\"value\":{\"status\"");
		}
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
