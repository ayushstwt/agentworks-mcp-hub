package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** That the docs are off by default is covered by the integration test. */
@HubTest
@TestPropertySource(properties = "mcphub.docs.public=true")
class OpenApiDocsTest {

	@LocalServerPort
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void describesTheApi() {
		HttpResponse<String> response = new HubClient(port).send("GET", "/v3/api-docs", null, null);

		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode docs = HubClient.json(response);
		JsonNode scheme = docs.at("/components/securitySchemes/adminKey");
		assertThat(scheme.path("name").asString()).isEqualTo("X-Admin-Key");
		assertThat(scheme.path("in").asString()).isEqualTo("header");
		assertThat(docs.path("paths").propertyNames()).contains("/api/v1/mcp-servers", "/api/v1/mcp-servers/{id}",
				"/api/v1/mcp-servers/{id}/refresh", "/api/v1/mcp-servers/{id}/tools", "/api/v1/tools",
				"/api/v1/tools/{toolId}/risk", "/api/v1/agents", "/api/v1/agents/{id}", "/api/v1/agents/{id}/tools",
				"/api/v1/agents/{id}/runs", "/api/v1/runs", "/api/v1/runs/{runId}", "/api/v1/runs/{runId}/cancel",
				"/api/v1/approvals", "/api/v1/approvals/{id}", "/api/v1/approvals/{id}/decision",
				"/api/v1/analytics/summary", "/api/v1/analytics/daily", "/api/v1/analytics/tools",
				"/api/v1/analytics/agents", "/api/v1/retention/preview", "/api/v1/limits");
		for (String example : List.of("/paths/~1api~1v1~1agents/post/responses/201",
				"/paths/~1api~1v1~1agents~1{id}~1tools/put/responses/409",
				"/paths/~1api~1v1~1agents~1{id}~1runs/post/responses/201",
				"/paths/~1api~1v1~1runs~1{runId}/get/responses/200",
				"/paths/~1api~1v1~1runs/get/responses/200",
				"/paths/~1api~1v1~1approvals~1{id}/get/responses/200",
				"/paths/~1api~1v1~1approvals~1{id}~1decision/post/responses/200",
				"/paths/~1api~1v1~1approvals~1{id}~1decision/post/responses/409",
				"/paths/~1api~1v1~1analytics~1summary/get/responses/200",
				"/paths/~1api~1v1~1analytics~1daily/get/responses/200",
				"/paths/~1api~1v1~1analytics~1tools/get/responses/200",
				"/paths/~1api~1v1~1analytics~1agents/get/responses/200",
				"/paths/~1api~1v1~1retention~1preview/get/responses/200",
				"/paths/~1api~1v1~1limits/get/responses/200",
				"/paths/~1api~1v1~1tools~1{toolId}~1risk/put/responses/200",
				"/paths/~1api~1v1~1tools~1{toolId}~1risk/put/responses/409")) {
			assertThat(docs.at(example).toString()).as(example).containsAnyOf("\"example\":{\"status\"", "\"value\":{\"status\"");
		}
		assertThat(docs.at("/paths/~1api~1v1~1mcp-servers/post/responses/201").toString()).contains("example");
		assertThat(docs.at("/components/schemas/CreateMcpServerRequest/properties/slug/example").asString())
			.isEqualTo("weather");
	}

	/** Everything that is not optional is required. A new field has to be added here on purpose. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "none", textBlock = """
			AgentRunResponse         | inputMessage finalAnswer errorCode finishedAt | steps pendingApprovalIds approvals
			AgentRunStepResponse     | toolId toolName approvalId | arguments result
			ApprovalResponse         | toolId arguments decidedAt decidedBy decisionReason executedAt | argumentsNote agentName runInputMessage untrustedToolDescription
			AgentResponse            | description model maxSteps | none
			AgentTool                | none | none
			McpServerResponse        | authHeaderName lastCheckedAt lastError | resetTools
			McpToolResponse          | title description definitionHash removedAt resetAt resetReason | none
			LimitsResponse           | none | none
			Limit                    | none | none
			RetentionPreviewResponse | cutoff oldestRunStartedAt | none
			AnalyticsSummaryResponse | successRate averageDurationMs p95DurationMs averageSteps dataAvailableFrom | none
			ApprovalSummary          | medianWaitMs p95WaitMs | none
			DailyAnalyticsResponse   | none | none
			ToolAnalyticsResponse    | errorRate averageDurationMs | none
			AgentAnalyticsResponse   | successRate averageSteps approvalDenialRate | none
			PageMetadata             | none | none
			ApiError                 | none | none
			ApiResponseAgentRunResponse      | none | errorCode metadata errors path
			ApiResponseListAgentRunResponse  | none | errorCode metadata errors path
			ApiResponseApprovalResponse      | none | errorCode metadata errors path
			ApiResponseListApprovalResponse  | none | errorCode metadata errors path
			""")
	void marksWhatIsAlwaysSentAndWhatCanBeNull(String name, String nullable, String optional) {
		JsonNode schema = docs().at("/components/schemas/" + name);
		Set<String> fields = new TreeSet<>(schema.get("properties").propertyNames());

		assertThat(fields.stream().filter(field -> isNullable(schema.at("/properties/" + field))))
			.containsExactlyInAnyOrderElementsOf(words(nullable));
		Set<String> required = new TreeSet<>(fields);
		required.removeAll(words(optional));
		assertThat(schema.get("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrderElementsOf(required);
	}

	@Test
	void requestsOnlyRequireWhatClientsHaveToSend() {
		assertThat(docs().at("/components/schemas/ApprovalDecisionRequest/required")).hasSize(1);
		assertThat(docs().at("/components/schemas/AgentRequest/required")).hasSize(3);
		JsonNode risk = docs().at("/components/schemas/ToolRiskRequest");
		assertThat(risk.get("required").valueStream().map(JsonNode::asString)).containsExactlyInAnyOrder("riskLevel",
				"definitionHash");
		assertThat(risk.at("/properties/definitionHash/pattern").asString()).isEqualTo("[0-9a-f]{64}");
	}

	@Test
	void theRiskEndpointDocumentsTheConflict() {
		JsonNode conflict = docs().at("/paths/~1api~1v1~1tools~1{toolId}~1risk/put/responses/409");

		assertThat(conflict.get("description").asString()).contains("E035");
		assertThat(conflict.toString()).contains("\"errorCode\":\"E035\"");
	}

	@Test
	void everyResponseWithADocumentedShapeKeepsToIt() {
		JsonNode docs = docs();
		assertThat(docs.at("/paths/~1api~1v1~1approvals~1{id}~1decision/post/responses/200/content")
			.valueStream()
			.map(content -> content.at("/schema/$ref").asString("")))
			.contains("#/components/schemas/ApiResponseApprovalResponse");
		JsonNode sort = docs.at("/paths/~1api~1v1~1approvals/get/parameters")
			.valueStream()
			.filter(parameter -> parameter.get("name").asString().equals("sort"))
			.findFirst()
			.orElseThrow();
		assertThat(sort.get("required").asBoolean()).isFalse();
		assertThat(sort.at("/schema/enum").valueStream().map(JsonNode::asString)).containsExactly("requestedAt",
				"expiresAt");

		new ResourceDatabasePopulator(new ClassPathResource("analytics-data.sql")).execute(dataSource);
		try {
			HubClient client = new HubClient(port);
			String week = "?from=2001-03-01&to=2001-03-07";
			for (String[] call : new String[][] { { "/api/v1/runs", "" }, { "/api/v1/runs/{runId}", "9005" },
					{ "/api/v1/runs/{runId}", "9013" }, { "/api/v1/agents", "" }, { "/api/v1/agents/{id}", "9001" },
					{ "/api/v1/agents/{id}/runs", "9001" }, { "/api/v1/approvals", "" }, { "/api/v1/tools", "" },
					{ "/api/v1/tools", "?includeRemoved=true" }, { "/api/v1/limits", "" },
					{ "/api/v1/mcp-servers", "" }, { "/api/v1/mcp-servers/{id}", "9001" },
					{ "/api/v1/analytics/summary", week }, { "/api/v1/analytics/summary", "" },
					{ "/api/v1/analytics/daily", week }, { "/api/v1/analytics/tools", week },
					{ "/api/v1/analytics/agents", week }, { "/api/v1/retention/preview", "" },
					{ "/api/v1/retention/preview", "?days=7" } }) {
				String path = call[0].contains("{") ? call[0].replaceFirst("\\{\\w+}", call[1]) : call[0] + call[1];
				HttpResponse<String> response = client.get(path);
				assertThat(response.statusCode()).as(path + response.body()).isEqualTo(200);
				String ref = docs.at("/paths/" + call[0].replace("/", "~1") + "/get/responses/200/content")
					.valueStream()
					.map(content -> content.at("/schema/$ref").asString(""))
					.filter(found -> !found.isEmpty())
					.findFirst()
					.orElseThrow();
				check(docs, docs.at(ref.substring(1)), HubClient.json(response), path);
			}
		}
		finally {
			for (String table : List.of("approval_request", "agent_run_step", "agent_run")) {
				jdbc.update("delete from " + table);
			}
			jdbc.update("delete from mcp_tool where server_id = 9001");
			jdbc.update("delete from mcp_server where id = 9001");
			jdbc.update("delete from agent where id between 9001 and 9004");
		}
	}

	@Test
	void servesTheUi() {
		HubClient client = new HubClient(port);

		HttpResponse<String> page = client.send("GET", "/swagger-ui/index.html", null, null);

		assertThat(page.statusCode()).isEqualTo(200);
		assertThat(page.body()).contains("swagger-ui");
		assertThat(client.send("GET", "/swagger-ui/swagger-ui-bundle.js", null, null).statusCode()).isEqualTo(200);
		assertThat(client.send("GET", HubClient.SERVERS, null, null).statusCode()).isEqualTo(401);
	}

	private JsonNode docs() {
		return HubClient.json(new HubClient(port).send("GET", "/v3/api-docs", null, null));
	}

	private static List<String> words(String text) {
		return text == null ? List.of() : List.of(text.split(" "));
	}

	private static boolean isNullable(JsonNode schema) {
		return schema.path("type").valueStream().anyMatch(type -> type.asString().equals("null"));
	}

	/** Finds missing fields, unknown fields and nulls that the document does not allow. */
	private static void check(JsonNode docs, JsonNode schema, JsonNode value, String path) {
		if (schema.has("$ref")) {
			check(docs, docs.at(schema.get("$ref").asString().substring(1)), value, path);
		}
		else if (value.isNull()) {
			assertThat(isNullable(schema)).as(path + " is null").isTrue();
		}
		else if (value.isArray()) {
			value.forEach(item -> check(docs, schema.get("items"), item, path + "[]"));
		}
		else if (schema.has("properties")) {
			assertThat(value.propertyNames()).as(path)
				.containsAll(schema.get("required").valueStream().map(JsonNode::asString).toList());
			value.forEachEntry((name, field) -> {
				assertThat(schema.get("properties").has(name)).as(path + "." + name).isTrue();
				check(docs, schema.at("/properties/" + name), field, path + "." + name);
			});
		}
	}

}
