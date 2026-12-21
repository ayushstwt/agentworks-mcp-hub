package com.ayushstwt.mcphub;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.AgentFixture.steps;
import static com.ayushstwt.mcphub.AgentFixture.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;

/** The real model client against a local stand-in for the provider, with everything logged at DEBUG. */
@HubTest
@TestPropertySource(properties = { "logging.level.root=DEBUG", "spring.ai.openai.max-retries=0" })
@ExtendWith({ RestoreLogLevels.class, OutputCaptureExtension.class })
class ModelProviderTest {

	private static final Queue<Reply> REPLIES = new ConcurrentLinkedQueue<>();

	private static final List<Request> REQUESTS = new CopyOnWriteArrayList<>();

	private static final HttpServer PROVIDER = startProvider();

	private record Reply(int status, String body) {
	}

	private record Request(String path, String authorization, JsonNode body) {
	}

	@LocalServerPort
	private int port;

	private AgentFixture hub;

	@DynamicPropertySource
	static void provider(DynamicPropertyRegistry registry) {
		registry.add("spring.ai.openai.base-url",
				() -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + "/openai/v1");
	}

	@AfterAll
	static void stopProvider() {
		PROVIDER.stop(0);
	}

	@BeforeEach
	void reset() {
		REPLIES.clear();
		REQUESTS.clear();
		hub = new AgentFixture(new HubClient(port));
	}

	@Test
	void aRunWithAToolCall(CapturedOutput output) throws Exception {
		try (TestMcpServer remote = new TestMcpServer(null)) {
			remote.addTool("add", "Adds", null, arguments -> "dummy-tool-result");
			String slug = uniqueSlug("calc");
			long agent = hub.agentWith(hub.register(slug, remote, null), "add");
			REPLIES.add(completion("""
					{"role": "assistant", "reasoning": "dummy-reasoning", "tool_calls": [{"id": "c1",
					"type": "function", "function": {"name": "%s.add", "arguments": "{\\"a\\":\\"dummy-argument\\"}"}}]}"""
				.formatted(slug), "tool_calls"));
			REPLIES.add(completion("""
					{"role": "assistant", "reasoning": "dummy-reasoning", "content": "dummy-reply"}""", "stop"));

			JsonNode run = hub.run(agent, "dummy-question");

			assertThat(run.get("status").asString()).isEqualTo("COMPLETED");
			assertThat(run.get("finalAnswer").asString()).isEqualTo("dummy-reply");
			assertThat(run.get("promptTokens").asInt()).isEqualTo(14);
			assertThat(run.toString()).doesNotContain("dummy-reasoning");
			assertThat(REQUESTS).hasSize(2).allSatisfy(request -> {
				assertThat(request.path()).isEqualTo("/openai/v1/chat/completions");
				assertThat(request.authorization()).isEqualTo("Bearer " + HubTest.PROVIDER_KEY);
				assertThat(request.body().get("model").asString()).isEqualTo("dummy-model");
				assertThat(request.body().has("temperature")).isFalse();
				assertThat(request.body().at("/tools/0/function/name").asString()).isEqualTo(slug + ".add");
				assertThat(request.body().toString()).doesNotContain("reasoning");
			});
			assertThat(REQUESTS.getFirst().body().at("/messages/0/role").asString()).isEqualTo("system");
			assertThat(REQUESTS.getLast().body().at("/messages/3/content").asString()).isEqualTo("dummy-tool-result");
			assertNothingLeaked(output);
		}
	}

	@ParameterizedTest
	@CsvSource({ "429, E023", "401, E022", "403, E022", "500, E022", "400, E024", "404, E024" })
	void providerErrorsGetASafeCode(int status, String code, CapturedOutput output) {
		REPLIES.add(new Reply(status, """
				{"error": {"message": "dummy-provider-detail", "code": "x", "failed_generation": "dummy-reply"}}"""));

		JsonNode run = hub.run(hub.agent(""), "dummy-question");

		assertThat(run.get("status").asString()).isEqualTo("FAILED");
		assertThat(run.get("errorCode").asString()).isEqualTo(code);
		assertThat(steps(run)).containsExactly("MODEL_CALL ERROR");
		assertThat(run.toString()).doesNotContain("dummy-provider-detail", "dummy-reply");
		assertNothingLeaked(output);
	}

	@Test
	void unusableAnswersGetASafeCode(CapturedOutput output) {
		REPLIES.add(new Reply(200, "dummy-provider-detail"));
		REPLIES.add(completion("{\"role\": \"assistant\", \"content\": \"\", \"reasoning\": \"dummy-reasoning\"}", "stop"));
		REPLIES.add(new Reply(200, "{\"id\": \"1\", \"object\": \"chat.completion\", \"created\": 1, \"model\": \"m\", "
				+ "\"choices\": []}"));
		long agent = hub.agent("");

		for (int i = 0; i < 3; i++) {
			assertThat(hub.run(agent, "dummy-question").get("errorCode").asString()).isEqualTo("E024");
		}
		assertNothingLeaked(output);
	}

	private static void assertNothingLeaked(CapturedOutput output) {
		String log = output.getAll();
		for (String text : List.of(HubTest.PROVIDER_KEY, HubTest.ADMIN_KEY, HubTest.SECRET_KEY, "dummy-question",
				"dummy-reply", "dummy-reasoning", "dummy-argument", "dummy-tool-result", "dummy-provider-detail",
				"You are a test agent")) {
			assertThat(log.contains(text)).as(text + " in the log").isFalse();
		}
		assertThat(log.contains("DEBUG")).isTrue();
	}

	private static Reply completion(String message, String finishReason) {
		return new Reply(200, """
				{"id": "1", "object": "chat.completion", "created": 1, "model": "dummy-model",
				"choices": [{"index": 0, "message": %s, "finish_reason": "%s"}],
				"usage": {"prompt_tokens": 7, "completion_tokens": 3, "total_tokens": 10}}"""
			.formatted(message, finishReason));
	}

	private static HttpServer startProvider() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
			server.createContext("/", exchange -> {
				try (exchange) {
					REQUESTS.add(new Request(exchange.getRequestURI().getPath(),
							exchange.getRequestHeaders().getFirst("Authorization"),
							JsonMapper.shared().readTree(exchange.getRequestBody().readAllBytes())));
					Reply reply = REPLIES.remove();
					byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().add("Content-Type", "application/json");
					exchange.sendResponseHeaders(reply.status(), body.length);
					exchange.getResponseBody().write(body);
				}
			});
			server.start();
			return server;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
