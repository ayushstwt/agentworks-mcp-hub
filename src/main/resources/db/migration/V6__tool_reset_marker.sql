-- Why a tool is UNCLASSIFIED again. Both null if it was never reset or was classified since.
ALTER TABLE mcp_tool ADD COLUMN reset_at TIMESTAMPTZ;
ALTER TABLE mcp_tool ADD COLUMN reset_reason VARCHAR(40);
ALTER TABLE mcp_tool ADD CONSTRAINT ck_mcp_tool_reset CHECK ((reset_at IS NULL) = (reset_reason IS NULL));
