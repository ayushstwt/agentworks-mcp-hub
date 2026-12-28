package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.Map;
import java.util.function.Consumer;

import com.ayushstwt.mcphub.registry.ScriptedMcpServer;
import com.ayushstwt.mcphub.registry.ScriptedMcpServer.Reply;
import com.ayushstwt.mcphub.registry.ScriptedMcpServer.Request;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.HubClient.SERVERS;
import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.HubClient.registration;
import static org.assertj.core.api.Assertions.assertThat;

/** Remote servers that send our credential back, in valid and in broken responses. Logs at DEBUG. */
@HubTest
@TestPropertySource(properties = { "logging.level.root=DEBUG", "mcphub.registry.read-timeout=3s",
		"mcphub.registry.discovery-timeout=5s" })
@ExtendWith({ RestoreLogLevels.class, OutputCaptureExtension.class })
class SecretLeakTest {

	private static final String TOKEN = "dummy-leak-token-12345";

	private static final String SECRET = "Bearer " + TOKEN;

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	enum Echo {

		VALID_TOOL(server -> server.on("tools/list", request -> request.result("""
				{"tools": [{"name": "echo", "title": "%1$s", "description": "got %1$s",
				"inputSchema": {"type": "object", "description": "%1$s"}}]}""".formatted(request.authorization())))),
		TOOL_NAME(server -> server.on("tools/list", request -> request.result("""
				{"tools": [{"name": "%s", "inputSchema": {"type": "object"}}]}""".formatted(TOKEN)))),
		SERVER_INFO(server -> server.on("initialize", request -> request.result("""
				{"protocolVersion": "2025-06-18", "capabilities": {"tools": {}}, "instructions": "%1$s",
				"serverInfo": {"name": "%1$s", "version": "%1$s"}}""".formatted(request.authorization())))),
		UNKNOWN_PROTOCOL_VERSION(server -> server.on("initialize", request -> request.result("""
				{"protocolVersion": "%1$s", "capabilities": {"tools": {}},
				"serverInfo": {"name": "x", "version": "1"}}""".formatted(request.authorization())))),
		SESSION_ID(server -> server.on("initialize", request -> request.result("""
				{"protocolVersion": "2025-06-18", "capabilities": {"tools": {}},
				"serverInfo": {"name": "x", "version": "1"}}""").with("Mcp-Session-Id", request.authorization()))
			.on("tools/list", request -> new Reply(404, null, "", Map.of()))),
		MALFORMED_INITIALIZE(server -> server.on("initialize", request -> Reply.json("{" + request.authorization()))),
		MALFORMED_TOOLS(server -> server.on("tools/list",
				request -> request.result("{\"tools\": \"" + request.authorization() + "\"}"))),
		MALFORMED_NOTIFICATION_REPLY(server -> server.on("notifications/initialized",
				request -> Reply.json("not expected: " + request.authorization()))),
		MALFORMED_EVENT_STREAM(server -> server.on("tools/list",
				request -> new Reply(200, "text/event-stream", "data: {" + request.authorization() + "\n\n", Map.of()))),
		UNKNOWN_MESSAGE(server -> server.on("tools/list", request -> new Reply(200, "text/event-stream",
				"event: message\ndata: {\"jsonrpc\": \"2.0\", \"method\": \"" + request.authorization() + "\"}\n\n",
				Map.of()))),
		UNKNOWN_CONTENT_TYPE(server -> server.on("tools/list",
				request -> new Reply(200, "text/plain", request.authorization(), Map.of()))),
		JSON_RPC_ERROR(server -> server.on("tools/list", request -> Reply.json("""
				{"jsonrpc": "2.0", "id": %s, "error": {"code": -32000, "message": "%2$s", "data": "%2$s"}}"""
			.formatted(request.id(), request.authorization())))),
		HTTP_ERROR(server -> server.on("initialize",
				request -> new Reply(500, "text/plain", request.authorization(), Map.of()))),
		UNAUTHORIZED(server -> server.on("initialize", request -> new Reply(401, "text/plain",
				request.authorization(), Map.of("WWW-Authenticate", "Bearer error=\"" + request.authorization() + "\""))));

		private final Consumer<ScriptedMcpServer> script;

		Echo(Consumer<ScriptedMcpServer> script) {
			this.script = script;
		}

	}

	@ParameterizedTest
	@EnumSource
	void aServerThatEchoesTheSecretCannotLeakIt(Echo echo, CapturedOutput output) {
		try (ScriptedMcpServer remote = new ScriptedMcpServer()) {
			echo.script.accept(remote);
			HubClient client = new HubClient(port);

			HttpResponse<String> created = client.post(SERVERS,
					registration("leak-" + echo.ordinal(), remote.url(), SECRET));

			assertThat(created.statusCode()).isEqualTo(201);
			String path = SERVERS + "/" + json(created).at("/data/id").asString();
			assertThat(client.post(path + "/refresh", null).statusCode()).isEqualTo(200);
			client.get(path);
			client.get(SERVERS + "?size=100");
			client.get(path + "/tools");
			client.get("/api/v1/tools?size=100&includeRemoved=true");
			client.get("/api/v1/limits");

			assertThat(remote.requests()).extracting(Request::authorization).contains(SECRET);
			assertNoSecrets(client, output);
		}
	}

	@Test
	void rejectedRequestsDoNotLeakTheirContent(CapturedOutput output) {
		HubClient client = new HubClient(port);
		String valid = registration("rejected", "http://127.0.0.1:9", SECRET);

		assertThat(client.post(SERVERS, valid.replace("Server rejected", "")).statusCode()).isEqualTo(400);
		assertThat(client.post(SERVERS, valid.replace(SECRET, SECRET + " ")).statusCode()).isEqualTo(400);
		assertThat(client.post(SERVERS, valid.replace(SECRET, SECRET + "\\n")).statusCode()).isEqualTo(400);
		assertThat(client.post(SERVERS, valid.replace("\"authSecret\": ", "\"authSecret\" ")).statusCode())
			.isEqualTo(400);
		assertThat(client.post(SERVERS, valid.replace("\"authSecret\"", "\"protocol\"")).statusCode()).isEqualTo(400);
		assertThat(client.post(SERVERS, valid.replace("127.0.0.1:9", "169.254.169.254")).statusCode()).isEqualTo(400);
		assertThat(client.send("GET", SERVERS, null, SECRET).statusCode()).isEqualTo(401);

		assertNoSecrets(client, output);
	}

	private void assertNoSecrets(HubClient client, CapturedOutput output) {
		String log = output.getAll();
		for (String secret : new String[] { TOKEN, HubTest.ADMIN_KEY, HubTest.SECRET_KEY }) {
			assertThat(log.contains(secret)).as("secret in the log").isFalse();
			assertThat(client.bodies()).noneMatch(body -> body.contains(secret));
		}
		assertThat(jdbc.queryForList("select last_error from mcp_server where last_error is not null", String.class))
			.noneMatch(error -> error.contains(TOKEN));
		assertThat(jdbc.queryForList("select row_to_json(t)::text from mcp_tool t", String.class))
			.noneMatch(row -> row.contains(TOKEN));
	}

}
