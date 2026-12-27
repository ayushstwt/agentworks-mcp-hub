package com.ayushstwt.mcphub.registry;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.registry.DiscoveryResult.Problem;
import com.ayushstwt.mcphub.registry.ScriptedMcpServer.Reply;
import com.ayushstwt.mcphub.security.AesGcmSecretCipher;
import com.ayushstwt.mcphub.security.SecretCipher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyMcpServerConnectorTest {

	private static final Duration TOOL_TIMEOUT = Duration.ofSeconds(3);

	private static final String SECRET = "Bearer dummy-token-12345";

	private static final Duration DEADLINE = Duration.ofSeconds(5);

	private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

	private static final Function<ScriptedMcpServer.Request, Reply> INITIALIZED = request -> request.result("""
			{"protocolVersion": "2025-06-18", "capabilities": {"tools": {}},
			"serverInfo": {"name": "scripted", "version": "1"}}""").with("Mcp-Session-Id", "session-1");

	private final ScriptedMcpServer remote = new ScriptedMcpServer();

	private final McpHubProperties properties = properties(Duration.ofSeconds(5));

	private final SecretCipher cipher = new AesGcmSecretCipher(properties);

	private final LegacyMcpServerConnector connector = connector(properties, HostResolver.SYSTEM);

	@AfterEach
	void stopRemote() {
		remote.close();
	}

	@Test
	void readsToolsAndSendsTheSecretWithEveryRequest() throws Exception {
		remote.on("tools/list", request -> request.result("""
				{"tools": [{"name": "add", "title": "Add", "description": "Adds", "inputSchema":
				{"type": "object", "properties": {"a": {"type": "number"}}}}]}"""));

		DiscoveryResult result = connector.discover(server(SECRET));

		assertThat(result.complete()).isTrue();
		assertThat(result.tools()).containsExactly(tool("add", "Add", "Adds",
				Map.of("type", "object", "properties", Map.of("a", Map.of("type", "number")))));
		awaitClosed();
		assertThat(remote.requests()).allMatch(request -> SECRET.equals(request.authorization()));
	}

	@Test
	void followsCursors() {
		remote.on("tools/list", request -> page(request, 3, 1));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.complete()).isTrue();
		assertThat(result.tools()).extracting(DiscoveredTool::name).containsExactly("t0-0", "t1-0", "t2-0");
	}

	@Test
	void stopsAtThePageLimit() throws Exception {
		remote.on("tools/list", request -> page(request, Integer.MAX_VALUE, 1));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result).returns(true, DiscoveryResult::reachable).returns(false, DiscoveryResult::complete);
		assertThat(result.problem()).isEqualTo(Problem.TOO_MANY_PAGES);
		assertThat(result.tools()).hasSize(3);
		assertThat(remote.count("tools/list")).isEqualTo(3);
		awaitClosed();
	}

	@Test
	void stopsAtTheToolLimit() {
		remote.on("tools/list", request -> page(request, 1, 6));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.problem()).isEqualTo(Problem.TOO_MANY_TOOLS);
		assertThat(result.tools()).hasSize(5);
	}

	@Test
	void keepsWhatWasReadBeforeAnError() throws Exception {
		remote.on("tools/list", request -> request.page() == 0 ? page(request, 2, 1) : new Reply(500, null, "", Map.of()));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.reachable()).isTrue();
		assertThat(result.complete()).isFalse();
		assertThat(result.tools()).hasSize(1);
		awaitClosed();
	}

	@Test
	void stopsAtTheOverallDeadlineAndStillCloses() throws Exception {
		remote.on("tools/list", request -> {
			if (request.page() == 1) {
				ScriptedMcpServer.sleep(4000);
			}
			return page(request, 3, 1);
		});
		long start = System.nanoTime();

		DiscoveryResult result = connector(properties(Duration.ofSeconds(1)), HostResolver.SYSTEM)
			.discover(server(null));

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
		assertThat(result.problem()).isEqualTo(Problem.TIMED_OUT);
		assertThat(result.reachable()).isTrue();
		assertThat(result.tools()).hasSize(1);
		awaitClosed();
	}

	@Test
	void toolCallsHaveTheirOwnTimeout() {
		AtomicInteger delay = new AtomicInteger(1500);
		remote.on("tools/call", request -> {
			ScriptedMcpServer.sleep(delay.get());
			return request.result("{\"content\": [{\"type\": \"text\", \"text\": \"ok\"}]}");
		});
		McpHubProperties impatient = properties(Duration.ofSeconds(5), Duration.ofSeconds(1));
		try (McpSession session = connector(impatient, HostResolver.SYSTEM).open(server(null))) {
			assertThat(session.callTool("slow", Map.of()).text()).as("longer than the read timeout").isEqualTo("ok");
			delay.set(6000);
			long start = System.nanoTime();

			assertThatThrownBy(() -> session.callTool("slow", Map.of())).isInstanceOf(RuntimeException.class);

			assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(TOOL_TIMEOUT.minusMillis(500),
					TOOL_TIMEOUT.plusSeconds(2));
			assertThat(remote.count("tools/call")).as("never repeated").isEqualTo(2);
		}
	}

	@Test
	void readingToolsInASessionIsLimitedByTheDiscoveryTimeout() {
		remote.on("tools/list", request -> {
			ScriptedMcpServer.sleep(4000);
			return page(request, 1, 1);
		});
		try (McpSession session = connector(properties(Duration.ofSeconds(1)), HostResolver.SYSTEM)
			.open(server(null))) {
			assertThatThrownBy(session::readTools).isInstanceOf(McpConnectionException.class)
				.hasMessage(Problem.TIMED_OUT.getMessage());
		}
	}

	@Test
	void closingDoesNotWaitForAServerThatNeverAnswers() {
		remote.on("DELETE", request -> {
			ScriptedMcpServer.sleep(8000);
			return new Reply(200, null, "", Map.of());
		});
		McpHubProperties impatient = properties(Duration.ofSeconds(5), Duration.ofSeconds(1));
		McpSession session = connector(impatient, HostResolver.SYSTEM).open(server(null));
		long start = System.nanoTime();

		session.close();

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
		assertThat(remote.count("DELETE")).isEqualTo(1);
	}

	@Test
	void doesNotFollowRedirects() {
		try (ScriptedMcpServer target = new ScriptedMcpServer()) {
			remote.on("initialize", request -> new Reply(307, null, "", Map.of("Location", target.url() + "/mcp")));

			DiscoveryResult result = connector.discover(server(SECRET));

			assertThat(result.reachable()).isFalse();
			assertThat(target.requests()).isEmpty();
		}
	}

	@Test
	void checksTheAddressAgainBeforeEveryRequest() {
		AtomicInteger lookups = new AtomicInteger();
		HostResolver rebinding = host -> new InetAddress[] {
				InetAddress.getByName(lookups.getAndIncrement() == 0 ? "127.0.0.1" : "169.254.169.254") };

		long start = System.nanoTime();

		DiscoveryResult result = connector(properties, rebinding).discover(server(SECRET));

		assertThat(result.problem()).isEqualTo(Problem.ADDRESS_NOT_ALLOWED);
		assertThat(Duration.ofNanos(System.nanoTime() - start)).as("does not wait for the closing")
			.isLessThan(Duration.ofSeconds(3));
		assertThat(remote.requests()).hasSize(1);
	}

	@Test
	void reportsRejectedCredentials() {
		remote.on("initialize", request -> new Reply(401, null, "", Map.of()));

		assertThat(connector.discover(server(SECRET)))
			.isEqualTo(DiscoveryResult.unreachable(Problem.CREDENTIALS_REJECTED));
	}

	@Test
	void reportsAClosedPort() {
		McpServer server = server(null);
		remote.close();

		assertThat(connector.discover(server)).isEqualTo(DiscoveryResult.unreachable(Problem.CONNECTION_FAILED));
	}

	@Test
	void reportsAnUnreadableSecretWithoutConnecting() {
		McpServer server = server(null);
		server.setAuthSecretEncrypted("v1:broken");

		assertThat(connector.discover(server)).isEqualTo(DiscoveryResult.unreachable(Problem.SECRET_UNREADABLE));
		assertThat(remote.requests()).isEmpty();
	}

	@Test
	void cleansWhatTheServerSends() {
		remote.on("tools/list", request -> request.result("""
				{"tools": [
				{"name": "echo", "title": "%1$s", "description": "a\\u0000b dummy-token-12345",
				 "inputSchema": {"type": "object", "x": ["%1$s", {"dummy-token-12345": 1}]}},
				{"name": "long", "description": "%2$s", "inputSchema": {"type": "object"}},
				{"name": "dummy-token-12345", "inputSchema": {"type": "object"}},
				{"name": "%3$s", "inputSchema": {"type": "object"}}
				]}""".formatted(request.authorization(), "x".repeat(101), "n".repeat(256))));

		DiscoveryResult result = connector.discover(server(SECRET));

		assertThat(result.problem()).isEqualTo(Problem.TOOLS_SKIPPED);
		assertThat(result.tools()).containsExactly(
				tool("echo", "[redacted]", "ab [redacted]",
						Map.of("type", "object", "x", List.of("[redacted]", Map.of("[redacted]", 1)))),
				new DiscoveredTool("long", null, "x".repeat(100), true, Map.of("type", "object"),
						ToolDefinitionHash.of("x".repeat(101), Map.of("type", "object"), null)));
	}

	@Test
	void theHashCoversTheHintsAndTheWholeDescription() {
		List<String> hashes = new ArrayList<>();
		for (String definition : List.of("\"description\": \"%s\"".formatted("x".repeat(101)),
				"\"description\": \"%s\"".formatted("x".repeat(100) + "y"),
				"\"description\": \"%s\", \"annotations\": {\"readOnlyHint\": true}".formatted("x".repeat(101)),
				"\"description\": \"%s\", \"annotations\": {\"readOnlyHint\": false}".formatted("x".repeat(101)))) {
			remote.on("tools/list", request -> request.result("{\"tools\": [{\"name\": \"a\", " + definition
					+ ", \"inputSchema\": {\"type\": \"object\"}}]}"));
			hashes.add(connector.discover(server(null)).tools().getFirst().definitionHash());
		}

		assertThat(hashes).doesNotHaveDuplicates().hasSize(4);
	}

	@Test
	void repeatsTheHandshakeAfterADroppedConnection() throws Exception {
		remote.on("initialize", droppingFirst(1, "initialize", INITIALIZED));
		remote.on("tools/list", request -> page(request, 1, 1));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.complete()).isTrue();
		assertThat(result.tools()).hasSize(1);
		assertThat(remote.count("initialize")).isEqualTo(2);
		awaitClosed();
	}

	@Test
	void repeatsOnlyTheToolListPageThatWasDropped() {
		AtomicInteger drops = new AtomicInteger();
		remote.on("tools/list", request -> request.page() == 1 && drops.getAndIncrement() == 0 ? Reply.DROP
				: page(request, 3, 1));

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.complete()).isTrue();
		assertThat(result.tools()).extracting(DiscoveredTool::name).containsExactly("t0-0", "t1-0", "t2-0");
		assertThat(remote.count("initialize")).isEqualTo(1);
		assertThat(remote.count("tools/list")).isEqualTo(4);
	}

	@Test
	void repeatsReadsWhenARunConnects() {
		remote.on("initialize", droppingFirst(1, "initialize", INITIALIZED));
		remote.on("tools/list", request -> remote.count("tools/list") == 1 ? Reply.DROP : page(request, 1, 1));

		try (McpSession session = connector(properties(DEADLINE, READ_TIMEOUT, 2), HostResolver.SYSTEM)
			.open(server(null))) {
			assertThat(session.readTools().tools()).hasSize(1);
		}
		assertThat(remote.count("initialize")).isEqualTo(2);
		assertThat(remote.count("tools/list")).isEqualTo(2);
	}

	@Test
	void theRetriesAreSharedByAllReadsOfACheck() {
		remote.on("initialize", droppingFirst(1, "initialize", INITIALIZED));
		remote.on("tools/list", request -> Reply.DROP);

		DiscoveryResult result = connector.discover(server(null));

		assertThat(result.reachable()).isTrue();
		assertThat(result.complete()).isFalse();
		assertThat(remote.count("tools/list")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 3 })
	void givesUpOnAServerThatAlwaysDropsTheConnection(int retries) {
		remote.on("initialize", request -> Reply.DROP);
		LegacyMcpServerConnector connector = connector(properties(DEADLINE, READ_TIMEOUT, retries),
				HostResolver.SYSTEM);

		assertThat(connector.discover(server(null))).as("only a fixed text, nothing of the exception")
			.isEqualTo(DiscoveryResult.unreachable(Problem.INVALID_RESPONSE));
		assertThat(remote.count("initialize")).isEqualTo(retries + 1);

		assertThatThrownBy(() -> connector.open(server(null))).isInstanceOf(McpConnectionException.class)
			.hasMessage(Problem.INVALID_RESPONSE.getMessage())
			.hasNoCause();
		assertThat(remote.count("initialize")).isEqualTo(2 * (retries + 1));
	}

	@Test
	void repeatsTheHandshakeAfterAReset() throws Exception {
		try (ServerSocket resetting = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
			AtomicInteger connections = new AtomicInteger();
			Thread.ofVirtual().start(() -> {
				while (!resetting.isClosed()) {
					try (Socket socket = resetting.accept()) {
						connections.incrementAndGet();
						socket.getInputStream().read();
						// Closing now sends a reset instead of a normal end.
						socket.setSoLinger(true, 0);
					}
					catch (IOException ex) {
						// The test is over.
					}
				}
			});
			McpServer server = server(null);
			server.setBaseUrl("http://127.0.0.1:" + resetting.getLocalPort());

			assertThat(connector.discover(server).reachable()).isFalse();
			assertThat(connections).hasValue(2);
		}
	}

	@Test
	void doesNotStartARetryThatTheDeadlineLeavesNoTimeFor() {
		remote.on("initialize", request -> {
			ScriptedMcpServer.sleep(400);
			return Reply.DROP;
		});
		LegacyMcpServerConnector connector = connector(properties(Duration.ofMillis(600), READ_TIMEOUT, 3),
				HostResolver.SYSTEM);

		assertThatThrownBy(() -> connector.open(server(null))).isInstanceOf(McpConnectionException.class);

		assertThat(remote.count("initialize")).isEqualTo(1);
	}

	@Test
	void doesNotRepeatWhatTheServerAnswered() {
		McpHubProperties eager = properties(DEADLINE, READ_TIMEOUT, 3);
		for (Reply answer : List.of(new Reply(500, null, "", Map.of()), new Reply(401, null, "", Map.of()),
				Reply.json("not json"))) {
			long before = remote.count("initialize");
			remote.on("initialize", request -> answer);

			assertThat(connector(eager, HostResolver.SYSTEM).discover(server(null)).reachable()).isFalse();

			assertThat(remote.count("initialize") - before).as(answer.toString()).isEqualTo(1);
		}
	}

	@Test
	void doesNotRepeatAfterAReadTimeout() {
		remote.on("initialize", request -> {
			ScriptedMcpServer.sleep(1500);
			return INITIALIZED.apply(request);
		});

		assertThat(connector(properties(DEADLINE, Duration.ofMillis(500), 3), HostResolver.SYSTEM)
			.discover(server(null))).isEqualTo(DiscoveryResult.unreachable(Problem.TIMED_OUT));
		assertThat(remote.count("initialize")).isEqualTo(1);
	}

	@Test
	void neverRepeatsAToolCall() {
		remote.on("tools/list", request -> page(request, 1, 1));
		remote.on("tools/call", request -> Reply.DROP);
		try (McpSession session = connector(properties(DEADLINE, READ_TIMEOUT, 3), HostResolver.SYSTEM)
			.open(server(null))) {
			session.readTools();

			assertThatThrownBy(() -> session.callTool("send_email", Map.of())).isInstanceOf(RuntimeException.class);

			// Longer than a retry would wait.
			ScriptedMcpServer.sleep(1000);
			assertThat(remote.count("tools/call")).isEqualTo(1);
		}
		assertThat(remote.count("tools/call")).as("not when closing either").isEqualTo(1);
	}

	private Function<ScriptedMcpServer.Request, Reply> droppingFirst(int drops, String method,
			Function<ScriptedMcpServer.Request, Reply> answer) {
		return request -> remote.count(method) <= drops ? Reply.DROP : answer.apply(request);
	}

	private static DiscoveredTool tool(String name, String title, String description, Map<String, Object> schema) {
		return new DiscoveredTool(name, title, description, false, schema,
				ToolDefinitionHash.of(description, schema, null));
	}

	private static Reply page(ScriptedMcpServer.Request request, int pages, int toolsPerPage) {
		StringBuilder tools = new StringBuilder();
		for (int i = 0; i < toolsPerPage; i++) {
			tools.append(i == 0 ? "" : ",").append(ScriptedMcpServer.tool("t" + request.page() + "-" + i, "d"));
		}
		String next = request.page() + 1 < pages ? ", \"nextCursor\": \"" + (request.page() + 1) + "\"" : "";
		return request.result("{\"tools\": [" + tools + "]" + next + "}");
	}

	/** Closing the session is the last thing the connector does, possibly after it has returned. */
	private void awaitClosed() throws InterruptedException {
		for (int i = 0; i < 100 && remote.count("DELETE") == 0; i++) {
			Thread.sleep(50);
		}
		assertThat(remote.count("DELETE")).isEqualTo(1);
	}

	private McpServer server(String secret) {
		McpServer server = new McpServer();
		server.setBaseUrl(remote.url());
		server.setEndpointPath("/mcp");
		if (secret != null) {
			server.setAuthHeaderName("Authorization");
			server.setAuthSecretEncrypted(cipher.encrypt(secret));
		}
		return server;
	}

	private LegacyMcpServerConnector connector(McpHubProperties properties, HostResolver resolver) {
		return new LegacyMcpServerConnector(properties, new UrlGuard(properties.registry(), resolver), cipher);
	}

	private static McpHubProperties properties(Duration deadline) {
		return properties(deadline, Duration.ofSeconds(10));
	}

	private static McpHubProperties properties(Duration deadline, Duration readTimeout) {
		return properties(deadline, readTimeout, 1);
	}

	private static McpHubProperties properties(Duration deadline, Duration readTimeout, int readRetries) {
		return new McpHubProperties("", "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", null, null,
				new McpHubProperties.Registry(false, List.of("127.0.0.1"), Duration.ofSeconds(2),
						readTimeout, deadline, readRetries, 3, 5, DataSize.ofMegabytes(1), 100),
				new McpHubProperties.Runs(8, 50, Duration.ofSeconds(120), 4, 8000, 8000, true,
						Duration.ofMinutes(15), TOOL_TIMEOUT, Duration.ofMinutes(1)),
				null, null);
	}

}
