package com.ayushstwt.mcpdemo;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.startup.Tomcat;
import tools.jackson.databind.json.JsonMapper;

/**
 * An example MCP server for trying out the hub: {@code add} is harmless, {@code send_email} stands
 * for a tool that needs an approval. It sends nothing and only writes a line to a file. It has no
 * access control, so it is not for production.
 */
public final class DemoMcpServer implements AutoCloseable {

	private static final int MAX_TEXT_LENGTH = 10_000;

	private final Tomcat tomcat = new Tomcat();

	private final McpSyncServer mcp;

	private final Path emails;

	/** @param port 0 for any free port */
	public DemoMcpServer(int port, Path emails) throws LifecycleException {
		this.emails = emails;
		HttpServletStreamableServerTransportProvider transport = HttpServletStreamableServerTransportProvider.builder()
			.mcpEndpoint("/mcp")
			.build();
		mcp = McpServer.sync(transport)
			.serverInfo("demo-mcp-server", "1.0.0")
			.capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
			.tools(tool("add", "Adds two numbers and returns the sum.",
					Map.of("a", Map.of("type", "number"), "b", Map.of("type", "number")), List.of("a", "b"), this::add),
					tool("send_email", "Sends an email to one recipient.",
							Map.of("to", Map.of("type", "string", "description", "Email address of the recipient"),
									"subject", Map.of("type", "string"), "body", Map.of("type", "string")),
							List.of("to", "subject", "body"), this::sendEmail))
			.build();

		tomcat.setBaseDir(System.getProperty("java.io.tmpdir"));
		tomcat.setPort(port);
		tomcat.getConnector();
		Context context = tomcat.addContext("", null);
		Tomcat.addServlet(context, "mcp", transport).setAsyncSupported(true);
		context.addServletMappingDecoded("/mcp", "mcp");
		tomcat.start();
	}

	public static void main(String[] args) throws LifecycleException {
		DemoMcpServer server = new DemoMcpServer(8090, Path.of("/data/emails.jsonl"));
		Runtime.getRuntime().addShutdownHook(new Thread(server::close));
		System.out.println("Demo MCP server listens on port " + server.port());
		server.tomcat.getServer().await();
	}

	int port() {
		return tomcat.getConnector().getLocalPort();
	}

	@Override
	public void close() {
		try {
			mcp.close();
			tomcat.stop();
			tomcat.destroy();
		}
		catch (LifecycleException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private String add(Map<String, Object> arguments) {
		return number(arguments, "a").add(number(arguments, "b")).toPlainString();
	}

	/** One JSON object per line. A line break in a text is escaped, so it cannot start a new line. */
	private synchronized String sendEmail(Map<String, Object> arguments) {
		Map<String, Object> email = new LinkedHashMap<>();
		email.put("time", Instant.now().toString());
		for (String field : List.of("to", "subject", "body")) {
			email.put(field, text(arguments, field));
		}
		try {
			Files.writeString(emails, JsonMapper.shared().writeValueAsString(email) + "\n", StandardOpenOption.CREATE,
					StandardOpenOption.APPEND);
		}
		catch (IOException ex) {
			throw new IllegalArgumentException("The email could not be written");
		}
		return "Email to " + email.get("to") + " was sent";
	}

	private static BigDecimal number(Map<String, Object> arguments, String name) {
		if (arguments.get(name) instanceof Number number && Math.abs(number.doubleValue()) < 1e100) {
			return new BigDecimal(number.toString());
		}
		throw new IllegalArgumentException(name + " must be a number");
	}

	private static String text(Map<String, Object> arguments, String name) {
		if (arguments.get(name) instanceof String text && !text.isBlank() && text.length() <= MAX_TEXT_LENGTH) {
			return text;
		}
		throw new IllegalArgumentException(name + " must be a text of 1 to " + MAX_TEXT_LENGTH + " characters");
	}

	private static SyncToolSpecification tool(String name, String description, Map<String, Object> properties,
			List<String> required, Function<Map<String, Object>, String> handler) {
		McpSchema.Tool tool = McpSchema.Tool
			.builder(name, Map.of("type", "object", "properties", properties, "required", required))
			.description(description)
			.build();
		return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
			try {
				return result(handler.apply(request.arguments() == null ? Map.of() : request.arguments()), false);
			}
			catch (IllegalArgumentException ex) {
				return result(ex.getMessage(), true);
			}
		}).build();
	}

	private static McpSchema.CallToolResult result(String text, boolean error) {
		return McpSchema.CallToolResult.builder(List.of(McpSchema.TextContent.builder(text).build()))
			.isError(error)
			.build();
	}

}
