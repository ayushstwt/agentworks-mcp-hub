package com.ayushstwt.mcphub;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.boot.test.web.server.LocalServerPort;

import static com.ayushstwt.mcphub.HubClient.SERVERS;
import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.HubClient.registration;
import static org.assertj.core.api.Assertions.assertThat;

/** The real application over HTTP, against a real MCP server. */
@HubTest
class McpRegistryIntegrationTest {

	private static final String SECRET = "Bearer dummy-token-12345";

	@LocalServerPort
	private int port;

	private HubClient client;

	@BeforeEach
	void createClient() {
		client = new HubClient(port);
	}

	@Test
	void registersAServerAndFollowsItsTools() throws Exception {
		try (TestMcpServer remote = new TestMcpServer(SECRET)) {
			remote.addTool("get_forecast", "Returns the forecast");
			remote.addTool("get_alerts", "Returns the alerts");

			HttpResponse<String> created = client.post(SERVERS, registration("weather", remote.url(), SECRET));

			assertThat(created.statusCode()).isEqualTo(201);
			JsonNode server = json(created).get("data");
			String path = SERVERS + "/" + server.get("id").asString();
			assertThat(created.headers().firstValue("Location")).hasValue(path);
			assertThat(server.get("status").asString()).isEqualTo("REACHABLE");
			assertThat(server.get("toolCount").asInt()).isEqualTo(2);
			assertThat(server.get("authSecretSet").asBoolean()).isTrue();
			assertThat(toolNames("/api/v1/tools?serverId=" + server.get("id").asString()))
				.containsExactly("weather.get_alerts", "weather.get_forecast");

			remote.removeTool("get_alerts");
			remote.removeTool("get_forecast");
			remote.addTool("get_forecast", "Returns the forecast for a week");
			remote.addTool("get_history", "Returns past weather");
			HttpResponse<String> refreshed = client.post(path + "/refresh", null);

			assertThat(refreshed.statusCode()).isEqualTo(200);
			assertThat(toolNames(path + "/tools")).containsExactly("weather.get_forecast", "weather.get_history");
			JsonNode forecast = json(client.get("/api/v1/tools?name=FORECAST")).get("data").get(0);
			assertThat(forecast.get("description").asString()).isEqualTo("Returns the forecast for a week");
			assertThat(forecast.at("/inputSchema/properties/city/type").asString()).isEqualTo("string");

			assertThat(client.send("DELETE", path, null, HubTest.ADMIN_KEY).statusCode()).isEqualTo(204);
			assertThat(client.get(path).statusCode()).isEqualTo(404);
			assertThat(toolNames("/api/v1/tools?name=forecast")).isEmpty();
		}
	}

	@Test
	void wrongCredentialIsReportedWithoutDetails() throws Exception {
		try (TestMcpServer remote = new TestMcpServer(SECRET)) {
			JsonNode server = json(client.post(SERVERS, registration("denied", remote.url(), "Bearer dummy-wrong")))
				.get("data");

			assertThat(server.get("status").asString()).isEqualTo("UNREACHABLE");
			assertThat(server.get("lastError").asString()).isEqualTo("The server rejected the credentials");
		}
	}

	@Test
	void missingAndWrongKeysGetTheSameAnswer() {
		HttpResponse<String> missing = client.send("GET", SERVERS, null, null);
		HttpResponse<String> wrong = client.send("GET", SERVERS, null, "dummy-wrong-key");

		assertThat(missing.statusCode()).isEqualTo(401);
		assertThat(wrong.statusCode()).isEqualTo(401);
		assertThat(withoutTimestamp(wrong)).isEqualTo(withoutTimestamp(missing)).contains("E004");
		assertThat(wrong.headers().map().keySet()).isEqualTo(missing.headers().map().keySet());
	}

	@Test
	void onlyHealthIsPublic() {
		HttpResponse<String> health = client.send("GET", "/actuator/health", null, null);
		assertThat(health.statusCode()).isEqualTo(200);
		assertThat(health.body()).doesNotContain("components");
		for (String path : List.of("/", "/actuator", "/actuator/env", "/v3/api-docs", "/swagger-ui/index.html",
				"/api/v1/tools", "/error", "/login")) {
			assertThat(client.send("GET", path, null, null).statusCode()).as(path).isEqualTo(401);
		}
		for (String path : List.of("/", "/actuator", "/actuator/env", "/v3/api-docs", "/swagger-ui/index.html")) {
			HttpResponse<String> response = client.get(path);
			assertThat(response.statusCode()).as(path).isEqualTo(403);
			assertThat(json(response).get("errorCode").asString()).isEqualTo("E010");
		}
	}

	@Test
	void corsIsClosed() {
		assertThat(client.send("GET", "/actuator/health", null, null, "Origin", "https://example.com")
			.headers()
			.firstValue("Access-Control-Allow-Origin")).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://169.254.169.254", "http://10.0.0.1", "http://192.168.1.1:8080", "http://[::1]",
			"http://[::ffff:169.254.169.254]" })
	void rejectsInternalAddresses(String url) {
		HttpResponse<String> response = client.post(SERVERS, registration("internal", url));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(json(response).get("errorCode").asString()).isEqualTo("E008");
		assertThat(json(response).get("message").asString()).isEqualTo("Server address is not allowed");
	}

	@Test
	void anUnreachableServerIsStillSaved() throws IOException {
		int closedPort;
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			closedPort = socket.getLocalPort();
		}

		HttpResponse<String> response = client.post(SERVERS, registration("down", "http://127.0.0.1:" + closedPort));

		assertThat(response.statusCode()).isEqualTo(201);
		assertThat(json(response).at("/data/status").asString()).isEqualTo("UNREACHABLE");
		assertThat(json(response).at("/data/lastError").asString()).isEqualTo("Could not connect to the server");
		assertThat(response.body()).doesNotContain("Exception", "\\tat ", "java.");
		assertThat(client.post(SERVERS, registration("down", "http://127.0.0.1:" + closedPort)).statusCode())
			.isEqualTo(409);
	}

	@Test
	void invalidRequestsGetTheMatchingError() {
		assertError(client.get(SERVERS + "/999999"), 404, "E002");
		assertError(client.get(SERVERS + "/999999/tools"), 404, "E002");
		assertError(client.get("/api/v1/unknown"), 404, "E001");
		assertError(client.get(SERVERS + "/abc"), 400, "E005");
		assertError(client.get(SERVERS + "?size=101"), 400, "E005");
		assertError(client.get("/api/v1/tools?page=-1"), 400, "E005");
		assertError(client.send("PATCH", SERVERS, "{}", HubTest.ADMIN_KEY), 405, "E012");
		assertError(client.post(SERVERS, "{"), 400, "E006");
		assertError(client.post(SERVERS, "{\"transport\": \"STDIO\"}"), 400, "E006");
		assertError(client.get("/api/v1//tools"), 400, "E006");
		assertError(client.post(SERVERS, registration("path", "https://example.com/mcp")), 400, "E007");
		assertError(client.post(SERVERS, registration("modern", "http://127.0.0.1:9").replace("{",
				"{\"protocol\": \"MODERN\",")), 400, "E009");
		JsonNode errors = json(client.get(SERVERS + "?size=101")).get("errors");
		assertThat(errors.get(0).get("field").asString()).isEqualTo("size");
	}

	@Test
	void listsArePaginated() {
		JsonNode page = json(client.get(SERVERS + "?page=0&size=1"));

		assertThat(page.get("data").size()).isLessThanOrEqualTo(1);
		assertThat(page.get("metadata").propertyNames()).containsExactlyInAnyOrder("currentPage", "pageSize",
				"totalPages", "totalItems");
	}

	private List<String> toolNames(String path) {
		return json(client.get(path)).get("data")
			.valueStream()
			.map(tool -> tool.get("qualifiedName").asString())
			.toList();
	}

	private static void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(json(response).get("errorCode").asString()).isEqualTo(code);
	}

	private static String withoutTimestamp(HttpResponse<String> response) {
		return response.body().replaceAll("\"timestamp\":\"[^\"]*\"", "");
	}

}
