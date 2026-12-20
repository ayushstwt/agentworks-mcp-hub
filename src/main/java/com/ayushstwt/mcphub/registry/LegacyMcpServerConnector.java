package com.ayushstwt.mcphub.registry;

import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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

import org.springframework.stereotype.Component;

/** Talks to servers of the legacy protocol generation over Streamable HTTP. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LegacyMcpServerConnector implements McpServerConnector {

	private static final int MAX_NAME_LENGTH = 255;

	private static final String REDACTED = "[redacted]";

	private final McpHubProperties properties;

	private final UrlGuard urlGuard;

	private final SecretCipher secretCipher;

	@Override
	public DiscoveryResult discover(McpServer server) {
		String secret;
		try {
			secret = server.getAuthSecretEncrypted() == null ? null
					: secretCipher.decrypt(server.getAuthSecretEncrypted());
		}
		catch (IllegalStateException ex) {
			return DiscoveryResult.unreachable(Problem.SECRET_UNREADABLE);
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

	private McpSyncClient createClient(McpServer server, String secret) {
		McpHubProperties.Registry registry = properties.registry();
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
			})
			.build();
		return McpClient.sync(transport)
			.requestTimeout(registry.readTimeout())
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
				client = createClient(server, secret);
				client.initialize();
				markReachable();
				result.complete(stoppedBy(readTools(client)));
			}
			catch (Exception ex) {
				result.complete(stoppedBy(problemOf(ex)));
			}
			finally {
				// Has no effect unless an Error got here.
				result.completeExceptionally(new IllegalStateException("Discovery ended without a result"));
				close(client);
			}
		}

		private void close(McpSyncClient client) {
			if (client == null) {
				return;
			}
			// After a timeout this thread is interrupted, which would also stop the closing.
			Thread.interrupted();
			try {
				if (!client.closeGracefully()) {
					client.close();
				}
			}
			catch (RuntimeException ex) {
				log.warn("MCP client for server {} did not close cleanly: {}", server.getId(),
						ex.getClass().getSimpleName());
				client.close();
			}
		}

		/** Returns what kept it from reading all tools, or null. */
		private Problem readTools(McpSyncClient client) {
			if (client.getServerCapabilities() == null || client.getServerCapabilities().tools() == null) {
				return null;
			}
			McpHubProperties.Registry registry = properties.registry();
			boolean skipped = false;
			String cursor = null;
			for (int page = 0; page < registry.maxToolPages(); page++) {
				McpSchema.ListToolsResult response = client.listTools(cursor);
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
			return new DiscoveredTool(name, shorten(clean(tool.title()), MAX_NAME_LENGTH), shortened, truncated,
					tool.inputSchema() == null ? Map.of() : cleanMap(tool.inputSchema()));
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
