package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** The order of the approvals and the names of their agents. */
@HubTest
class ApprovalListTest {

	private static final String APPROVALS = "/api/v1/approvals";

	private static final String MINE = APPROVALS + "?agentId=8401";

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private HubClient client;

	/** Ids, request times and expiry times are all in different orders. 840003 and 840004 have the same times. */
	@BeforeEach
	void loadData() {
		client = new HubClient(port);
		jdbc.update("""
				insert into agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
				values (8401, now(), now(), true, true, 'Gone', 'approval-list', 'private-prompt', true)
				""");
		jdbc.update("""
				insert into agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, prompt_tokens,
				completion_tokens, started_at, finished_at)
				values (840000, now(), now(), true, false, 8401, 'CANCELLED', 0, 0, '2004-01-01Z', '2004-01-02Z')
				""");
		jdbc.update("""
				insert into approval_request (id, created_on, updated_on, is_active, is_deleted, version, run_id, step_seq,
				tool_call_id, tool_name, server_slug, definition_hash, destination_hash, arguments_hash,
				arguments_redacted, status, requested_at, expires_at)
				select id, now(), now(), true, false, 0, 840000, 1, 'call-' || id, 'seed.mail', 'seed', 'x', 'x', 'x', false,
				status, cast(requested as timestamptz), cast(expires as timestamptz)
				from (values (840001, 'CANCELLED', '2004-01-01T12:00:00Z', '2004-01-01T13:00:00Z'),
				(840002, 'DENIED', '2004-01-01T10:00:00Z', '2004-01-01T15:00:00Z'),
				(840003, 'CANCELLED', '2004-01-01T11:00:00Z', '2004-01-01T12:00:00Z'),
				(840004, 'CANCELLED', '2004-01-01T11:00:00Z', '2004-01-01T12:00:00Z'),
				(840005, 'CANCELLED', '2004-01-01T09:00:00Z', '2004-01-01T14:00:00Z'))
				as a (id, status, requested, expires)
				""");
	}

	@AfterEach
	void removeData() {
		jdbc.update("delete from approval_request where run_id = 840000");
		jdbc.update("delete from agent_run where id = 840000");
		jdbc.update("delete from agent where id = 8401");
	}

	@Test
	void withoutSortTheHighestIdComesFirstAsBefore() {
		assertThat(ids(MINE)).containsExactly(840005L, 840004L, 840003L, 840002L, 840001L);
		assertThat(ids(APPROVALS + "?size=100"))
			.isEqualTo(jdbc.queryForList("select id from approval_request order by id desc limit 100", Long.class));
	}

	@Test
	void theEarliestExpiryComesFirst() {
		assertThat(ids(MINE + "&sort=expiresAt")).containsExactly(840003L, 840004L, 840001L, 840005L, 840002L);
		assertThat(ids(MINE + "&sort=expiresAt&status=CANCELLED")).containsExactly(840003L, 840004L, 840001L, 840005L);
		assertThat(ids(MINE + "&sort=expiresAt&size=2&page=1")).containsExactly(840001L, 840005L);
	}

	@Test
	void theLatestRequestComesFirst() {
		assertThat(ids(MINE + "&sort=requestedAt")).containsExactly(840001L, 840004L, 840003L, 840002L, 840005L);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "id", "EXPIRESAT", "expiresAt,desc", "expiresAt&sort=requestedAt", "version" })
	void otherOrdersAreRefused(String sort) {
		HttpResponse<String> response = client.get(APPROVALS + "?sort=" + sort);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
		assertThat(json(response).get("errorCode").asString()).isEqualTo("E005");
		assertThat(json(response).at("/errors/0/field").asString()).isEqualTo("sort");
	}

	@Test
	void theNameOfADeletedAgentIsPartOfTheListAndOfASingleApproval() {
		JsonNode page = json(client.get(MINE));

		assertThat(page.get("data")).hasSize(5).allSatisfy(approval -> {
			assertThat(approval.get("agentName").asString()).isEqualTo("Gone");
			assertThat(approval.has("runInputMessage")).isFalse();
			assertThat(approval.has("untrustedToolDescription")).isFalse();
		});
		assertThat(json(client.get(APPROVALS + "/840001")).at("/data/agentName").asString()).isEqualTo("Gone");
	}

	private List<Long> ids(String path) {
		HttpResponse<String> response = client.get(path);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return json(response).get("data").valueStream().map(approval -> approval.get("id").asLong()).toList();
	}

}
