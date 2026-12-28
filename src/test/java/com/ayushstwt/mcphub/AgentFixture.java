package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import tools.jackson.databind.JsonNode;

import static com.ayushstwt.mcphub.HubClient.SERVERS;
import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** Sets up servers and agents through the API. Every server and agent gets a slug of its own. */
class AgentFixture {

	static final String AGENTS = "/api/v1/agents";

	private static final AtomicInteger COUNTER = new AtomicInteger();

	private final HubClient client;

	AgentFixture(HubClient client) {
		this.client = client;
	}

	static String uniqueSlug(String prefix) {
		return prefix + "-" + COUNTER.incrementAndGet();
	}

	/** Returns the id of the new server. */
	long register(String slug, TestMcpServer remote, String secret) {
		HttpResponse<String> response = client.post(SERVERS, secret == null ? HubClient.registration(slug, remote.url())
				: HubClient.registration(slug, remote.url(), secret));
		assertThat(json(response).at("/data/status").asString()).isEqualTo("REACHABLE");
		return json(response).at("/data/id").asLong();
	}

	long toolId(long serverId, String name) {
		return tool(serverId, name).get("id").asLong();
	}

	String riskOf(long serverId, String name) {
		return tool(serverId, name).get("riskLevel").asString();
	}

	/** Reads the tool and classifies it as it is now. */
	HttpResponse<String> classify(long toolId, String level) {
		return classify(toolId, level, hashOf(toolId));
	}

	HttpResponse<String> classify(long toolId, String level, String definitionHash) {
		return client.put("/api/v1/tools/" + toolId + "/risk",
				"{\"riskLevel\": \"" + level + "\", \"definitionHash\": \"" + definitionHash + "\"}");
	}

	long agent(String settings) {
		HttpResponse<String> response = client.post(AGENTS, agentJson(uniqueSlug("agent"), settings));
		assertThat(response.statusCode()).isEqualTo(201);
		return json(response).at("/data/id").asLong();
	}

	/** @param settings more JSON properties, starting with a comma, or an empty text */
	static String agentJson(String slug, String settings) {
		return """
				{"name": "Agent", "slug": "%s", "systemPrompt": "You are a test agent."%s}""".formatted(slug, settings);
	}

	/** An agent with these tools of the server, which are classified as SAFE. */
	long agentWith(long serverId, String... names) {
		long agent = agent("");
		long[] ids = Arrays.stream(names).mapToLong(name -> toolId(serverId, name)).toArray();
		Arrays.stream(ids).forEach(id -> assertThat(classify(id, "SAFE").statusCode()).isEqualTo(200));
		assertThat(attach(agent, ids).statusCode()).isEqualTo(200);
		return agent;
	}

	/** An agent with these tools, given as name and level. */
	long agentWithLevels(long serverId, String... namesAndLevels) {
		long agent = agent("");
		long[] ids = new long[namesAndLevels.length / 2];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = toolId(serverId, namesAndLevels[2 * i]);
			assertThat(classify(ids[i], namesAndLevels[2 * i + 1]).statusCode()).isEqualTo(200);
		}
		assertThat(attach(agent, ids).statusCode()).isEqualTo(200);
		return agent;
	}

	HttpResponse<String> decide(long approvalId, String decision) {
		return client.post("/api/v1/approvals/" + approvalId + "/decision", "{\"decision\": \"" + decision + "\"}");
	}

	JsonNode approval(long id) {
		return json(client.get("/api/v1/approvals/" + id)).get("data");
	}

	/** The ids of what has to be decided before the run can go on. */
	static List<Long> pending(JsonNode run) {
		return run.path("pendingApprovalIds").valueStream().map(JsonNode::asLong).toList();
	}

	/** Waits until the run has ended or is paused again, and returns it. */
	JsonNode awaitEnd(long runId) {
		JsonNode run = trace(runId);
		for (int i = 0; i < 300 && (run.get("status").asString().equals("RUNNING")
				|| (run.get("status").asString().equals("AWAITING_APPROVAL") && pending(run).isEmpty())); i++) {
			try {
				Thread.sleep(50);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(ex);
			}
			run = trace(runId);
		}
		return run;
	}

	HttpResponse<String> attach(long agentId, long... toolIds) {
		return client.put(AGENTS + "/" + agentId + "/tools", "{\"toolIds\": " + Arrays.toString(toolIds) + "}");
	}

	List<String> toolsOf(long agentId) {
		return json(client.get(AGENTS + "/" + agentId)).at("/data/tools")
			.valueStream()
			.map(tool -> tool.get("qualifiedName").asString())
			.toList();
	}

	HttpResponse<String> start(long agentId, String message) {
		return client.post(AGENTS + "/" + agentId + "/runs", "{\"message\": \"" + message + "\"}");
	}

	/** Runs the agent and returns the run as it was saved, with all steps. */
	JsonNode run(long agentId, String message) {
		HttpResponse<String> response = start(agentId, message);
		assertThat(response.statusCode()).isEqualTo(201);
		return trace(json(response).at("/data/id").asLong());
	}

	JsonNode trace(long runId) {
		return json(client.get("/api/v1/runs/" + runId)).get("data");
	}

	/** The steps as "TYPE OUTCOME tool". */
	static List<String> steps(JsonNode run) {
		return run.get("steps")
			.valueStream()
			.map(step -> (step.get("type").asString() + " " + step.get("outcome").asString() + " "
					+ step.path("toolName").asString(""))
				.strip())
			.toList();
	}

	private String hashOf(long toolId) {
		for (int page = 0;; page++) {
			JsonNode tools = json(client.get("/api/v1/tools?includeRemoved=true&size=100&page=" + page));
			for (JsonNode tool : tools.get("data")) {
				if (tool.get("id").asLong() == toolId) {
					return tool.get("definitionHash").asString();
				}
			}
			assertThat(page + 1).as("tool " + toolId + " is on a later page")
				.isLessThan(tools.at("/metadata/totalPages").asInt());
		}
	}

	JsonNode tool(long serverId, String name) {
		return json(client.get("/api/v1/tools?size=100&serverId=" + serverId)).get("data")
			.valueStream()
			.filter(tool -> tool.get("name").asString().equals(name))
			.findFirst()
			.orElseThrow();
	}

}
