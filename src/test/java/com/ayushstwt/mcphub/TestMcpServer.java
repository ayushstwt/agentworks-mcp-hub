package com.ayushstwt.mcphub;

import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;

/** A real MCP server built with the SDK. It only answers requests with the expected credential. */
class TestMcpServer implements AutoCloseable {

	private final Tomcat tomcat = new Tomcat();

	private final McpSyncServer mcp;

	TestMcpServer(String expectedAuthorization) throws LifecycleException {
		HttpServletStreamableServerTransportProvider transport = HttpServletStreamableServerTransportProvider.builder()
			.mcpEndpoint("/mcp")
			.build();
		mcp = McpServer.sync(transport)
			.serverInfo("test-server", "1")
			.capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
			.build();

		tomcat.setBaseDir(System.getProperty("java.io.tmpdir"));
		tomcat.setHostname("127.0.0.1");
		tomcat.setPort(0);
		tomcat.getConnector().setProperty("address", "127.0.0.1");
		Context context = tomcat.addContext("", null);
		FilterDef filter = new FilterDef();
		filter.setFilterName("authorization");
		filter.setFilter(new AuthorizationFilter(expectedAuthorization));
		filter.setAsyncSupported("true");
		context.addFilterDef(filter);
		FilterMap filterMap = new FilterMap();
		filterMap.setFilterName("authorization");
		filterMap.addURLPattern("/*");
		context.addFilterMap(filterMap);
		Wrapper servlet = Tomcat.addServlet(context, "mcp", transport);
		servlet.setAsyncSupported(true);
		context.addServletMappingDecoded("/mcp", "mcp");
		tomcat.start();
	}

	String url() {
		return "http://127.0.0.1:" + tomcat.getConnector().getLocalPort();
	}

	void addTool(String name, String description) {
		McpSchema.Tool tool = McpSchema.Tool.builder(name,
				Map.of("type", "object", "properties", Map.of("city", Map.of("type", "string"))))
			.description(description)
			.build();
		mcp.addTool(SyncToolSpecification.builder()
			.tool(tool)
			.callHandler((exchange, request) -> McpSchema.CallToolResult.builder(List.of()).build())
			.build());
	}

	void removeTool(String name) {
		mcp.removeTool(name);
	}

	@Override
	public void close() throws LifecycleException {
		mcp.close();
		tomcat.stop();
		tomcat.destroy();
	}

	private static final class AuthorizationFilter extends HttpFilter {

		private final String expected;

		private AuthorizationFilter(String expected) {
			this.expected = expected;
		}

		@Override
		protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
				throws java.io.IOException, ServletException {
			if (expected.equals(request.getHeader("Authorization"))) {
				chain.doFilter(request, response);
			}
			else {
				response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			}
		}

	}

}
