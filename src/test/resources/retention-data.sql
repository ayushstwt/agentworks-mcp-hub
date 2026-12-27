-- One old run (100 days) and one young run (10 days) in every status, each with two steps, a decided
-- approval and a leftover state. Two more old runs must stay: one still has a pending approval, and
-- one started long ago but finished recently. "private-text" must never be logged or returned.
INSERT INTO agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
VALUES (880000000, now(), now(), true, false, 'Retention', 'retention', 'private-text', true);

INSERT INTO agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
	final_answer, prompt_tokens, completion_tokens, active_ms, started_at, finished_at)
SELECT 880000000 + age + n, now(), now(), true, false, 880000000, status, 'private-text', 'private-text', 10, 5, 1000,
	now() - age * interval '1 day' - interval '1 minute',
	CASE WHEN status NOT IN ('RUNNING', 'AWAITING_APPROVAL') THEN now() - age * interval '1 day' END
FROM (VALUES (1, 'COMPLETED'), (2, 'FAILED'), (3, 'TIMED_OUT'), (4, 'MAX_STEPS_REACHED'), (5, 'CANCELLED'),
	(6, 'RUNNING'), (7, 'AWAITING_APPROVAL')) AS s (n, status), (VALUES (100), (10)) AS a (age);

INSERT INTO agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
	prompt_tokens, completion_tokens, active_ms, started_at, finished_at)
VALUES (880000201, now(), now(), true, false, 880000000, 'FAILED', 'private-text', 0, 0, 0, now() - interval '101 days',
	now() - interval '100 days'),
	(880000202, now(), now(), true, false, 880000000, 'FAILED', 'private-text', 0, 0, 0, now() - interval '102 days',
	now() - interval '1 day');

-- The rows of some children are marked as deleted. They have to go with their run as well.
INSERT INTO agent_run_step (created_on, updated_on, is_active, is_deleted, run_id, seq, type, arguments, result, outcome,
	duration_ms)
SELECT now(), now(), true, seq = 2, id, seq, 'MODEL_CALL', 'private-text', 'private-text', 'SUCCESS', 1
FROM agent_run, generate_series(1, 2) seq;

INSERT INTO approval_request (created_on, updated_on, is_active, is_deleted, version, run_id, step_seq, tool_call_id,
	tool_name, server_slug, definition_hash, destination_hash, arguments_hash, arguments_display, arguments_redacted,
	status, requested_at, expires_at)
SELECT now(), now(), true, false, 0, id, 1, 'call-1', 'seed.mail', 'seed', 'x', 'x', 'x', 'private-text', false,
	CASE WHEN status = 'AWAITING_APPROVAL' OR id = 880000201 THEN 'PENDING' ELSE 'APPROVED' END, started_at, started_at
FROM agent_run;

INSERT INTO agent_run_state (created_on, updated_on, is_active, is_deleted, run_id, state_encrypted, format_version,
	created_at, expires_at)
SELECT now(), now(), true, false, id, 'private-text', 1, started_at, started_at FROM agent_run;
