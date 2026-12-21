package com.ayushstwt.mcphub.registry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A minimal MCP server whose answers can be replaced per JSON-RPC method, to simulate servers that
 * are broken, slow or hostile.
 */
public class ScriptedMcpServer implements AutoCloseable {

	private static final JsonMapper JSON = JsonMapper.shared();

	private final HttpServer http;

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	private final Map<String, Function<Request, Reply>> script = new ConcurrentHashMap<>();

	private final List<Request> requests = new CopyOnWriteArrayList<>();

	public ScriptedMcpServer() {
		try {
			http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		on("initialize", request -> request.result("""
				{"protocolVersion": "2025-06-18", "capabilities": {"tools": {}},
				"serverInfo": {"name": "scripted", "version": "1"}}""").with("Mcp-Session-Id", "session-1"));
		on("notifications/initialized", request -> new Reply(202, null, "", Map.of()));
		on("tools/list", request -> request.result("{\"tools\": []}"));
		on("GET", request -> new Reply(405, null, "", Map.of()));
		on("DELETE", request -> new Reply(200, null, "", Map.of()));
		http.createContext("/", this::handle);
		http.setExecutor(executor);
		http.start();
	}

	/** @param method a JSON-RPC method, or GET or DELETE for requests without a body */
	public final ScriptedMcpServer on(String method, Function<Request, Reply> answer) {
		script.put(method, answer);
		return this;
	}

	public String url() {
		return "http://127.0.0.1:" + port();
	}

	public int port() {
		return http.getAddress().getPort();
	}

	public List<Request> requests() {
		return requests;
	}

	public long count(String method) {
		return requests.stream().filter(request -> request.method().equals(method)).count();
	}

	@Override
	public void close() {
		http.stop(0);
		executor.shutdownNow();
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			JsonNode json = body.isEmpty() ? JSON.createObjectNode() : JSON.readTree(body);
			String method = json.has("method") ? json.get("method").asString() : exchange.getRequestMethod();
			String cursor = json.path("params").path("cursor").asString("");
			Request request = new Request(method, json.path("id").toString(), cursor,
					exchange.getRequestHeaders().getFirst("Authorization"));
			requests.add(request);
			Reply reply = script.getOrDefault(method, ignored -> new Reply(404, null, "", Map.of())).apply(request);
			if (reply == Reply.DROP) {
				return;
			}
			reply.headers().forEach(exchange.getResponseHeaders()::add);
			if (reply.contentType() != null) {
				exchange.getResponseHeaders().add("Content-Type", reply.contentType());
			}
			byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
			if (bytes.length > 0) {
				exchange.getResponseBody().write(bytes);
			}
		}
	}

	public static String tool(String name, String description) {
		return """
				{"name": "%s", "description": "%s", "inputSchema": {"type": "object"}}""".formatted(name, description);
	}

	public static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	public record Request(String method, String id, String cursor, String authorization) {

		public Reply result(String json) {
			return Reply.json("{\"jsonrpc\": \"2.0\", \"id\": " + id + ", \"result\": " + json + "}");
		}

		/** The n-th tool page, starting at 0. The cursor is the page number. */
		public int page() {
			return cursor.isEmpty() ? 0 : Integer.parseInt(cursor);
		}

	}

	public record Reply(int status, String contentType, String body, Map<String, String> headers) {

		/** Closes the connection without an answer, after the request was read. */
		public static final Reply DROP = new Reply(0, null, "", Map.of());

		public static Reply json(String body) {
			return new Reply(200, "application/json", body, Map.of());
		}

		public Reply with(String header, String value) {
			return new Reply(status, contentType, body, Map.of(header, value));
		}

	}

}
