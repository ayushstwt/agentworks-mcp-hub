package com.ayushstwt.mcphub.exception;

import java.util.Map;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.CreateMcpServerRequest;
import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class ControllerExceptionHandlerTest {

	private static final String SENSITIVE = "dummy-sensitive-detail";

	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController())
		.setControllerAdvice(new ControllerExceptionHandler())
		.build();

	@Test
	void notFound() throws Exception {
		expectError(mvc.perform(get("/items/42")), 404, "E002")
			.andExpect(jsonPath("$.message").value("MCP server with id 42 not found"))
			.andExpect(jsonPath("$.path").value("/items/42"));
	}

	@Test
	void validationErrorsAreListedPerField() throws Exception {
		expectError(mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\": \"\", \"slug\": \"Not OK\", \"baseUrl\": \"https://example.com\"}")), 400, "E005")
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("name", "slug")));
	}

	@Test
	void unexpectedErrorsHideInternalsAndAreLoggedWithoutTheirMessage(CapturedOutput output) throws Exception {
		expectError(mvc.perform(get("/broken")), 500, "INTERNAL_ERROR")
			.andExpect(jsonPath("$.message").value("An unexpected error occurred"))
			.andExpect(content().string(not(containsString(SENSITIVE))));

		assertThat(output).contains("IllegalArgumentException", "FailingController").doesNotContain(SENSITIVE);
	}

	@Test
	void concurrentChange() throws Exception {
		expectError(mvc.perform(get("/conflict")), 409, "E011");
	}

	@Test
	void springsOwnClientErrorsKeepTheirStatus(CapturedOutput output) throws Exception {
		expectError(mvc.perform(delete("/items/1")), 405, "E012").andExpect(header().string("Allow", "GET"));
		expectError(mvc.perform(post("/items").contentType(MediaType.TEXT_PLAIN).content("x")), 415, "E014");
		expectError(mvc.perform(get("/broken").accept(MediaType.IMAGE_PNG)), 406, "E013");
		expectError(mvc.perform(get("/items/abc")), 400, "E005").andExpect(jsonPath("$.errors[0].field").value("id"));
		expectError(mvc.perform(get("/search")), 400, "E005").andExpect(jsonPath("$.errors[0].field").value("q"));
		expectError(mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON).content("{" + SENSITIVE)), 400,
				"E006")
			.andExpect(content().string(not(containsString(SENSITIVE))));

		assertThat(output).contains("WARN").doesNotContain("ERROR").doesNotContain(SENSITIVE);
	}

	private static ResultActions expectError(ResultActions actions, int status, String code) throws Exception {
		return actions.andExpect(status().is(status))
			.andExpect(jsonPath("$.status").value("error"))
			.andExpect(jsonPath("$.errorCode").value(code))
			.andExpect(jsonPath("$.data").hasJsonPath())
			.andExpect(jsonPath("$.data").isEmpty())
			.andExpect(jsonPath("$.timestamp").isNotEmpty());
	}

	@RestController
	static class FailingController {

		@GetMapping("/items/{id}")
		void item(@PathVariable Long id) {
			throw new ResourceNotFoundException(ErrorMessages.E002, id);
		}

		@PostMapping("/items")
		void create(@Valid @RequestBody CreateMcpServerRequest request) {
		}

		@GetMapping(path = "/broken", produces = MediaType.APPLICATION_JSON_VALUE)
		Map<String, String> broken() {
			throw new IllegalArgumentException(SENSITIVE);
		}

		@GetMapping("/conflict")
		void conflict() {
			throw new ObjectOptimisticLockingFailureException("McpServer", 1L);
		}

		@GetMapping("/search")
		void search(@RequestParam String q) {
		}

	}

}
