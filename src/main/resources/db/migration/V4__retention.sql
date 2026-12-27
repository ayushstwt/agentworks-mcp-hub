-- For finding the oldest finished runs. Runs that are not finished have no time and are not in the index.
CREATE INDEX idx_agent_run_finished ON agent_run (finished_at, id) WHERE finished_at IS NOT NULL;
