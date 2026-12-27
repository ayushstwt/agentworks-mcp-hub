-- For listing the newest runs of all agents.
CREATE INDEX idx_agent_run_started ON agent_run (started_at, id);
