package com.ayushstwt.mcpdemo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** Talks to the server with the SDK client over Streamable HTTP, like the hub does. */
class DemoMcpServerTest {

	@TempDir
	Path directory;

	private Path emails;

	private DemoMcpServer server;

	private McpSyncClient client;

	private McpSchema.InitializeResult handshake;

	@BeforeEach
	void connect() throws Exception {
		emails = directory.resolve("emails.jsonl");
		server = new DemoMcpServer(0, emails);
		client = McpClient
			.sync(HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + server.port()).endpoint("/mcp").build())
			.build();
		handshake = client.initialize();
	}

	@AfterEach
	void close() {
		client.closeGracefully();
		server.close();
	}

	@Test
	void speaksTheLegacyProtocolAndOffersTwoTools() {
		assertThat(handshake.protocolVersion()).isIn("2025-03-26", "2025-06-18", "2025-11-25");
		assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name)
			.containsExactlyInAnyOrder("add", "send_email");
	}

	@Test
	void addsWithoutRoundingErrors() {
		assertThat(call("add", Map.of("a", 2, "b", 3))).isEqualTo("5");
		assertThat(call("add", Map.of("a", 0.1, "b", 0.2))).isEqualTo("0.3");
		assertThat(emails).doesNotExist();
	}

	@Test
	void writesOneLinePerEmail() throws Exception {
		call("send_email", Map.of("to", "test@example.com", "subject", "Sum", "body", "5\n{\"to\": \"forged\"}"));

		assertThat(Files.readAllLines(emails)).singleElement()
			.asString()
			.contains("\"to\":\"test@example.com\"", "\"subject\":\"Sum\"");
	}

	@Test
	void refusesIncompleteCalls() {
		assertThat(failed("add", Map.of("a", 1, "b", "x"))).isTrue();
		assertThat(failed("send_email", Map.of("to", "test@example.com"))).isTrue();
		assertThat(emails).doesNotExist();
	}

	private String call(String tool, Map<String, Object> arguments) {
		McpSchema.CallToolResult result = client.callTool(McpSchema.CallToolRequest.builder(tool).arguments(arguments).build());
		assertThat(result.isError()).isNotEqualTo(true);
		return ((McpSchema.TextContent) result.content().getFirst()).text();
	}

	private boolean failed(String tool, Map<String, Object> arguments) {
		return Boolean.TRUE.equals(
				client.callTool(McpSchema.CallToolRequest.builder(tool).arguments(arguments).build()).isError());
	}

}
