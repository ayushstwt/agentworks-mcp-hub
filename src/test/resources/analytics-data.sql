-- Runs from 2001-03-01 to 2001-03-07, just outside of it, and one paused run much later. Nothing starts
-- on 2001-03-03. The expected numbers in AnalyticsTest were calculated by hand from this file.
-- "private-text" stands for everything that must never be part of an analytics response.
INSERT INTO agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled) VALUES
	(9001, now(), now(), true, false, 'Alpha', 'seed-alpha', 'private-text', true),
	(9002, now(), now(), true, true,  'Beta',  'seed-beta',  'private-text', true),
	(9003, now(), now(), true, false, 'Gamma', 'seed-gamma', 'private-text', true),
	(9004, now(), now(), true, false, 'Idle',  'seed-idle',  'private-text', true);

INSERT INTO mcp_server (id, created_on, updated_on, is_active, is_deleted, version, name, slug, base_url, transport,
	protocol, status, discovery_complete) VALUES
	(9001, now(), now(), true, false, 0, 'Seed', 'seed', 'http://127.0.0.1:1', 'STREAMABLE_HTTP', 'LEGACY',
	'NEVER_CHECKED', false);

INSERT INTO mcp_tool (id, created_on, updated_on, is_active, is_deleted, server_id, name, description,
	description_truncated, input_schema, discovered_at)
SELECT id, now(), now(), true, false, 9001, name, 'private-text', false, '{}', now()
FROM (VALUES (9001, 'add'), (9002, 'mail'), (9003, 'wipe'), (9004, 'Zip')) AS t (id, name);

INSERT INTO agent_run (id, created_on, updated_on, is_active, is_deleted, input_message, final_answer, agent_id,
	started_at, status, error_code, prompt_tokens, completion_tokens, active_ms, finished_at)
SELECT id, now(), now(), true, false, 'private-text', 'private-text', agent, cast(started AS timestamptz), status,
	error, prompt, completion, active,
	CASE WHEN status NOT IN ('RUNNING', 'AWAITING_APPROVAL') THEN cast(started AS timestamptz) + interval '3 hours' END
FROM (VALUES
	(9000, 9001, '2001-02-28T23:59:59.999999Z', 'COMPLETED',         NULL,   9999, 9999, 99999),
	(9001, 9001, '2001-03-01T00:00:00Z',        'COMPLETED',         NULL,   100,  10,   1000),
	(9002, 9001, '2001-03-01T23:59:59.999999Z', 'COMPLETED',         NULL,   200,  20,   2000),
	-- Already the empty 3rd in Asia/Kolkata.
	(9003, 9002, '2001-03-02T20:00:00Z',        'FAILED',            'E024', 50,   0,    3000),
	(9004, 9002, '2001-03-02T12:00:00Z',        'TIMED_OUT',         NULL,   60,   6,    4000),
	-- Waited two hours for its approval.
	(9005, 9001, '2001-03-04T10:00:00Z',        'COMPLETED',         NULL,   300,  30,   5000),
	(9006, 9003, '2001-03-04T00:00:00Z',        'COMPLETED',         NULL,   100,  10,   6000),
	(9007, 9003, '2001-03-05T08:00:00Z',        'CANCELLED',         NULL,   10,   1,    7000),
	(9008, 9003, '2001-03-05T09:00:00Z',        'FAILED',            'E029', 20,   2,    8000),
	(9009, 9001, '2001-03-06T10:00:00Z',        'MAX_STEPS_REACHED', NULL,   400,  40,   9000),
	-- Cut off, once before and once after a pause.
	(9010, 9001, '2001-03-06T11:00:00Z',        'FAILED',            'E026', 0,    0,    0),
	(9016, 9002, '2001-03-06T12:00:00Z',        'FAILED',            'E026', 5,    0,    123456),
	(9011, 9003, '2001-03-06T13:00:00Z',        'COMPLETED',         NULL,   30,   3,    10000),
	(9012, 9001, '2001-03-07T10:00:00Z',        'RUNNING',           NULL,   0,    0,    0),
	(9013, 9003, '2001-03-07T23:30:00Z',        'AWAITING_APPROVAL', NULL,   70,   7,    500),
	(9014, 9001, '2001-03-08T00:00:00Z',        'COMPLETED',         NULL,   9999, 9999, 99999),
	(9015, 9003, '2001-06-01T00:00:00Z',        'AWAITING_APPROVAL', NULL,   9999, 9999, 99999)
) AS t (id, agent, started, status, error, prompt, completion, active);

-- Model calls
INSERT INTO agent_run_step (created_on, updated_on, is_active, is_deleted, run_id, seq, type, result, outcome,
	duration_ms)
SELECT now(), now(), true, false, run, n, 'MODEL_CALL', 'private-text', 'SUCCESS', 400
FROM (VALUES (9000, 9), (9001, 2), (9002, 3), (9003, 1), (9004, 2), (9005, 2), (9006, 2), (9007, 1), (9008, 1),
	(9009, 5), (9010, 1), (9016, 1), (9011, 2), (9012, 1), (9013, 1), (9014, 9), (9015, 9)) AS t (run, calls),
	generate_series(1, calls) n;

INSERT INTO agent_run_step (created_on, updated_on, is_active, is_deleted, run_id, seq, type, tool_id, tool_name,
	arguments, result, outcome, duration_ms)
SELECT now(), now(), true, false, run, seq, 'TOOL_CALL', tool, name, 'private-text', 'private-text', outcome, duration
FROM (VALUES
	(9000, 101, 9001, 'seed.add',     'ERROR',   7777),
	(9001, 101, 9001, 'seed.add',     'SUCCESS', 10),
	(9002, 101, 9001, 'seed.add',     'SUCCESS', 30),
	(9002, 102, 9001, 'seed.add',     'ERROR',   50),
	(9004, 101, 9001, 'seed.add',     'ERROR',   110),
	(9004, 102, 9004, 'seed.Zip',     'SUCCESS', 5),
	(9005, 103, 9002, 'seed.mail',    'SUCCESS', 200),
	(9006, 103, 9002, 'seed.mail',    'DENIED',  0),
	(9009, 101, 9001, 'seed.add',     'DENIED',  0),
	-- The model made this name up.
	(9009, 102, NULL, 'private-text', 'DENIED',  0),
	(9011, 103, 9002, 'seed.mail',    'DENIED',  0),
	(9012, 101, 9001, 'seed.add',     'SUCCESS', 20),
	(9014, 101, 9001, 'seed.add',     'ERROR',   7777)
) AS t (run, seq, tool, name, outcome, duration);

-- Approval steps, which are neither model calls nor tool calls
INSERT INTO agent_run_step (created_on, updated_on, is_active, is_deleted, run_id, seq, type, tool_id, tool_name,
	outcome, duration_ms)
VALUES (now(), now(), true, false, 9005, 101, 'APPROVAL_REQUESTED', 9002, 'seed.mail', 'PENDING', 0),
	(now(), now(), true, false, 9005, 102, 'APPROVAL_DECIDED', 9002, 'seed.mail', 'APPROVED', 7200000);

INSERT INTO approval_request (created_on, updated_on, is_active, is_deleted, version, run_id, step_seq, tool_call_id,
	tool_id, tool_name, server_slug, definition_hash, destination_hash, arguments_hash, arguments_display,
	arguments_redacted, decision_reason, status, decided_by, requested_at, expires_at, decided_at)
SELECT now(), now(), true, false, 0, r.id, 1, 'call-1', tool, name, 'seed', 'x', 'x', 'x', 'private-text', false,
	'private-text', t.status, decided_by, r.started_at, r.started_at + interval '1 day',
	r.started_at + wait * interval '1 second'
FROM (VALUES
	(9005, 9002, 'seed.mail', 'APPROVED',  'admin',  7200),
	(9006, 9002, 'seed.mail', 'DENIED',    'admin',  60),
	(9007, 9002, 'seed.mail', 'CANCELLED', 'admin',  500),
	(9008, 9002, 'seed.mail', 'EXPIRED',   'system', 1800),
	-- Approved by an admin, then denied by the hub, because the tool was changed.
	(9011, 9002, 'seed.mail', 'DENIED',    'system', 45),
	(9013, 9003, 'seed.wipe', 'PENDING',   NULL,     NULL),
	(9015, 9003, 'seed.wipe', 'PENDING',   NULL,     NULL)
) AS t (run, tool, name, status, decided_by, wait) JOIN agent_run r ON r.id = t.run;
