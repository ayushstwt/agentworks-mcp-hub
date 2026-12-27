package com.ayushstwt.mcphub;

import org.junit.jupiter.api.BeforeEach;

import org.springframework.test.context.TestPropertySource;

/** The same numbers when only metadata of runs is stored. */
@TestPropertySource(properties = "mcphub.runs.store-content=false")
class AnalyticsWithoutContentTest extends AnalyticsTest {

	/** Leaves in the prepared runs what the hub would have stored. */
	@BeforeEach
	void removeContent() {
		jdbc.update("update agent_run set input_message = null, final_answer = null");
		jdbc.update("update agent_run_step set arguments = null, result = null");
		jdbc.update("update agent_run_step set tool_name = '[unknown tool]' where type = 'TOOL_CALL' and tool_id is null");
		jdbc.update("update approval_request set arguments_display = null");
	}

}
