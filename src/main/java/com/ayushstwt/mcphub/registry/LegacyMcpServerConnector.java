package com.ayushstwt.mcphub.registry;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.exception.BaseException;
import com.ayushstwt.mcphub.registry.DiscoveryResult.Problem;
import com.ayushstwt.mcphub.security.SecretCipher;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/** Talks to servers of the legacy protocol generation over Streamable HTTP. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LegacyMcpServerConnector implements McpServerConnector {

	private static final int MAX_NAME_LENGTH = 255;

	private static final String REDACTED = "[redacted]";

	/** Less than the 10 seconds the SDK waits for a session to close. */
	private static final Duration MAX_CLOSE_TIME = Duration.ofSeconds(5);

	private static final Duration RETRY_DELAY = Duration.ofMillis(250);

	private final McpHubProperties properties;

	private final UrlGuard urlGuard;

	private final SecretCipher secretCipher;

	@Override
	public DiscoveryResult discover(McpServer server) {
		String secret;
		try {
			secret = secretOf(server);
		}
		catch (McpConnectionException ex) {
			return DiscoveryResult.unreachable(ex.getProblem());
		}
		Discovery discovery = new Discovery(server, secret);
		Thread worker = Thread.ofVirtual().name("mcp-discovery-" + server.getId()).start(discovery);
		try {
			return discovery.result.get(properties.registry().discoveryTimeout().toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException ex) {
			worker.interrupt();
			return discovery.stoppedBy(Problem.TIMED_OUT);
		}
		catch (InterruptedException ex) {
			worker.interrupt();
			Thread.currentThread().interrupt();
			return discovery.stoppedBy(Problem.TIMED_OUT);
		}
		catch (ExecutionException ex) {
			return discovery.stoppedBy(Problem.INVALID_RESPONSE);
		}
	}

	@Override
	public McpSession open(McpServer server) {
		String secret = secretOf(server);
		ReadRetries retries = new ReadRetries();
		try {
			McpSyncClient client = connect(server, secret, properties.runs().toolTimeout(), retries);
			return new Session(server, secret, client, retries);
		}
		catch (RuntimeException ex) {
			throw new McpConnectionException(problemOf(ex));
		}
	}

	/** Every attempt has a client of its own, because a failed one may have half a session. */
	private McpSyncClient connect(McpServer server, String secret, Duration requestTimeout, ReadRetries retries) {
		while (true) {
			McpSyncClient client = createClient(server, secret, requestTimeout);
			try {
				client.initialize();
				return client;
			}
			catch (RuntimeException ex) {
				// Closing can take longer than the deadline allows, so nothing waits for it.
				Thread.ofVirtual().name("mcp-close-" + server.getId()).start(() -> close(client, server));
				if (!retries.allowAnother(ex)) {
					throw ex;
				}
			}
		}
	}

	private String secretOf(McpServer server) {
		try {
			return server.getAuthSecretEncrypted() == null ? null
					: secretCipher.decrypt(server.getAuthSecretEncrypted());
		}
		catch (IllegalStateException ex) {
			throw new McpConnectionException(Problem.SECRET_UNREADABLE);
		}
	}

	/** @param requestTimeout for every request after the first one; the SDK has only one per client */
	private McpSyncClient createClient(McpServer server, String secret, Duration requestTimeout) {
		McpHubProperties.Registry registry = properties.registry();
		Duration closeTimeout = registry.readTimeout().compareTo(MAX_CLOSE_TIME) < 0 ? registry.readTimeout()
				: MAX_CLOSE_TIME;
		HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(server.getBaseUrl())
			.endpoint(server.getEndpointPath())
			.customizeClient(
					client -> client.followRedirects(HttpClient.Redirect.NEVER).proxy(HttpClient.Builder.NO_PROXY))
			.connectTimeout(registry.connectTimeout())
			.maxResponseSize(Math.toIntExact(registry.maxResponseSize().toBytes()))
			// Runs before every request, including the ones that close the session.
			.addHttpRequestCustomizer((request, method, uri, body, context) -> {
				urlGuard.check(uri.getHost());
				if (secret != null) {
					request.setHeader(server.getAuthHeaderName(), secret);
				}
				if ("DELETE".equals(method)) {
					// Without an answer to this the SDK would never release the connections of the session.
					request.timeout(closeTimeout);
				}
			})
			.build();
		return McpClient.sync(transport)
			.requestTimeout(requestTimeout)
			.initializationTimeout(registry.readTimeout())
			.build();
	}

	private static Problem problemOf(Throwable ex) {
		int depth = 0;
		for (Throwable cause = ex; cause != null && depth < 20; cause = cause.getCause(), depth++) {
			if (cause instanceof BaseException known && known.getErrorMessage() == ErrorMessages.E008) {
				return Problem.ADDRESS_NOT_ALLOWED;
			}
			if (cause instanceof McpHttpClientTransportAuthorizationException) {
				return Problem.CREDENTIALS_REJECTED;
			}
			if (cause instanceof TimeoutException || cause instanceof HttpTimeoutException) {
				return Problem.TIMED_OUT;
			}
			if (cause instanceof ConnectException) {
				return Problem.CONNECTION_FAILED;
			}
		}
		return Problem.INVALID_RESPONSE;
	}

	/**
	 * Whether the connection could not be opened or was lost. Not for a server that is just slow,
	 * nor for any answer it gave.
	 */
	private static boolean isConnectionLost(Throwable ex) {
		int depth = 0;
		for (Throwable cause = ex; cause != null && depth < 20; cause = cause.getCause(), depth++) {
			if (cause instanceof SocketException || cause instanceof EOFException
					|| cause instanceof ClosedChannelException || cause instanceof HttpConnectTimeoutException) {
				return true;
			}
			// On some systems a reset is a plain IOException.
			if (cause.getClass() == IOException.class && "Connection reset".equals(cause.getMessage())) {
				return true;
			}
		}
		return false;
	}

	private static void close(McpSyncClient client, McpServer server) {
		if (client == null) {
			return;
		}
		// After a timeout this thread is interrupted, which would also stop the closing.
		Thread.interrupted();
		try {
			if (!client.closeGracefully()) {
				log.warn("MCP client for server {} did not close in time", server.getId());
				client.close();
			}
		}
		catch (RuntimeException ex) {
			log.warn("MCP client for server {} did not close cleanly: {}", server.getId(),
					ex.getClass().getSimpleName());
			client.close();
		}
	}

	/**
	 * The retries of one check, shared by its handshake and all its tool list pages. Only for these
	 * two, which change nothing on the server. A tool call must never be repeated.
	 */
	private final class ReadRetries {

		private final long deadline = System.nanoTime() + properties.registry().discoveryTimeout().toNanos();

		private int left = properties.registry().readRetries();

		/** Uses up one retry and waits a moment, or returns false if the failure is final. */
		private boolean allowAnother(RuntimeException ex) {
			if (left == 0 || !isConnectionLost(ex)
					|| deadline - System.nanoTime() <= RETRY_DELAY.toNanos()) {
				return false;
			}
			left--;
			try {
				Thread.sleep(RETRY_DELAY);
				return true;
			}
			catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return false;
			}
		}

	}

	/** Keeps the client open for the tool calls of one run. */
	@RequiredArgsConstructor
	private final class Session implements McpSession {

		private final McpServer server;

		private final String secret;

		private final McpSyncClient client;

		private final ReadRetries retries;

		@Override
		public DiscoveryResult readTools() {
			Discovery discovery = new Discovery(server, secret);
			discovery.markReachable();
			CompletableFuture<DiscoveryResult> result = new CompletableFuture<>();
			// The client's own timeout is meant for tool calls, so this one is watched from outside.
			Thread worker = Thread.ofVirtual().name("mcp-tools-" + server.getId()).start(() -> {
				try {
					result.complete(discovery.stoppedBy(discovery.readTools(client, retries)));
				}
				catch (Throwable ex) {
					result.completeExceptionally(new McpConnectionException(problemOf(ex)));
				}
			});
			try {
				return result.get(properties.registry().discoveryTimeout().toMillis(), TimeUnit.MILLISECONDS);
			}
			catch (TimeoutException ex) {
				worker.interrupt();
				throw new McpConnectionException(Problem.TIMED_OUT);
			}
			catch (InterruptedException ex) {
				worker.interrupt();
				Thread.currentThread().interrupt();
				throw new McpConnectionException(Problem.TIMED_OUT);
			}
			catch (ExecutionException ex) {
				throw (McpConnectionException) ex.getCause();
			}
		}

		/** Exactly one attempt, whatever happens: the call may have been executed before the connection was lost. */
		@Override
		public ToolResult callTool(String name, Map<String, Object> arguments) {
			McpSchema.CallToolResult result = client
				.callTool(McpSchema.CallToolRequest.builder(name).arguments(arguments).build());
			return new ToolResult(Boolean.TRUE.equals(result.isError()), textOf(result));
		}

		@Override
		public void close() {
			LegacyMcpServerConnector.close(client, server);
		}

		private static String textOf(McpSchema.CallToolResult result) {
			if (result.content().isEmpty() && result.structuredContent() != null) {
				return JsonMapper.shared().writeValueAsString(result.structuredContent());
			}
			return result.content().stream().map(content -> switch (content) {
				case McpSchema.TextContent text -> Objects.toString(text.text(), "");
				case McpSchema.EmbeddedResource embedded
						when embedded.resource() instanceof McpSchema.TextResourceContents text ->
					Objects.toString(text.text(), "");
				default -> "[content that is not text was left out]";
			}).collect(Collectors.joining("\n"));
		}

	}

	/** One connection. Keeps what was read so far, so that a timeout does not lose it. */
	private final class Discovery implements Runnable {

		private final CompletableFuture<DiscoveryResult> result = new CompletableFuture<>();

		private final Map<String, DiscoveredTool> tools = new LinkedHashMap<>();

		private final McpServer server;

		private final String secret;

		private boolean reachable;

		private Discovery(McpServer server, String secret) {
			this.server = server;
			this.secret = secret;
		}

		@Override
		public void run() {
			McpSyncClient client = null;
			try {
				ReadRetries retries = new ReadRetries();
				client = connect(server, secret, properties.registry().readTimeout(), retries);
				markReachable();
				result.complete(stoppedBy(readTools(client, retries)));
			}
			catch (Exception ex) {
				result.complete(stoppedBy(problemOf(ex)));
			}
			finally {
				// Has no effect unless an Error got here.
				result.completeExceptionally(new IllegalStateException("Discovery ended without a result"));
				close(client, server);
			}
		}

		/** Returns what kept it from reading all tools, or null. */
		private Problem readTools(McpSyncClient client, ReadRetries retries) {
			if (client.getServerCapabilities() == null || client.getServerCapabilities().tools() == null) {
				return null;
			}
			McpHubProperties.Registry registry = properties.registry();
			boolean skipped = false;
			String cursor = null;
			for (int page = 0; page < registry.maxToolPages(); page++) {
				McpSchema.ListToolsResult response = listTools(client, cursor, retries);
				for (McpSchema.Tool tool : response.tools()) {
					DiscoveredTool read = read(tool);
					if (read == null) {
						skipped = true;
					}
					else if (!add(read, registry.maxToolsPerServer())) {
						return Problem.TOO_MANY_TOOLS;
					}
				}
				cursor = response.nextCursor();
				if (cursor == null || cursor.isEmpty()) {
					return skipped ? Problem.TOOLS_SKIPPED : null;
				}
			}
			return Problem.TOO_MANY_PAGES;
		}

		private static McpSchema.ListToolsResult listTools(McpSyncClient client, String cursor, ReadRetries retries) {
			while (true) {
				try {
					return client.listTools(cursor);
				}
				catch (RuntimeException ex) {
					if (!retries.allowAnother(ex)) {
						throw ex;
					}
				}
			}
		}

		private synchronized void markReachable() {
			reachable = true;
		}

		private synchronized boolean add(DiscoveredTool tool, int limit) {
			if (tools.size() >= limit && !tools.containsKey(tool.name())) {
				return false;
			}
			tools.putIfAbsent(tool.name(), tool);
			return true;
		}

		private synchronized DiscoveryResult stoppedBy(Problem problem) {
			return new DiscoveryResult(reachable, problem, List.copyOf(tools.values()));
		}

		/** Returns null if the name cannot be stored as it is. */
		private DiscoveredTool read(McpSchema.Tool tool) {
			String name = tool.name();
			if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH || !name.equals(clean(name))) {
				return null;
			}
			String description = clean(tool.description());
			String shortened = shorten(description, properties.registry().maxDescriptionLength());
			boolean truncated = description != null && shortened.length() < description.length();
			Map<String, Object> schema = tool.inputSchema() == null ? Map.of() : cleanMap(tool.inputSchema());
			return new DiscoveredTool(name, shorten(clean(tool.title()), MAX_NAME_LENGTH), shortened, truncated, schema,
					ToolDefinitionHash.of(description, schema, tool.annotations()));
		}

		/**
		 * Removes NUL characters, which Postgres cannot store, and any copy of our own credential
		 * that the server sends back.
		 */
		private String clean(String text) {
			if (text == null) {
				return null;
			}
			String result = text.replace("\u0000", "");
			if (secret != null) {
				result = result.replace(secret, REDACTED);
				// "Bearer abc" can also come back as just "abc".
				String token = secret.substring(secret.lastIndexOf(' ') + 1);
				if (token.length() >= 8) {
					result = result.replace(token, REDACTED);
				}
			}
			return result;
		}

		private Map<String, Object> cleanMap(Map<?, ?> map) {
			Map<String, Object> result = new LinkedHashMap<>();
			map.forEach((key, value) -> result.put(clean(String.valueOf(key)), cleanValue(value)));
			return result;
		}

		private Object cleanValue(Object value) {
			if (value instanceof String text) {
				return clean(text);
			}
			if (value instanceof Map<?, ?> map) {
				return cleanMap(map);
			}
			if (value instanceof List<?> list) {
				List<Object> result = new ArrayList<>();
				list.forEach(item -> result.add(cleanValue(item)));
				return result;
			}
			return value;
		}

		private static String shorten(String text, int limit) {
			if (text == null || text.length() <= limit) {
				return text;
			}
			// Do not cut a surrogate pair in half.
			return text.substring(0, Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit);
		}

	}

}
