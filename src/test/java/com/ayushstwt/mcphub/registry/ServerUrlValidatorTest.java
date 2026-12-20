package com.ayushstwt.mcphub.registry;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.AppException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class ServerUrlValidatorTest {

	private final ServerUrlValidator validator = new ServerUrlValidator();

	@ParameterizedTest
	@CsvSource({ "https://mcp.example.com, https://mcp.example.com", "HTTP://MCP.Example.com:8080/, http://mcp.example.com:8080",
			"http://[::1]:8080, http://[::1]:8080" })
	void normalizesBaseUrls(String input, String expected) {
		assertThat(validator.normalizeBaseUrl(input)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "mcp.example.com", "ftp://example.com", "file:///etc/passwd", "http:///mcp",
			"https://example.com/mcp", "https://example.com?x=1", "https://example.com#x",
			"https://user:password@example.com", "https://example.com:0", "https://example.com:70000",
			"https://exa mple.com", "https://example.com\\@other.com", "http:example.com" })
	void rejectsOtherBaseUrls(String input) {
		assertInvalidUrl(() -> validator.normalizeBaseUrl(input));
	}

	@Test
	void usesTheDefaultEndpointPath() {
		assertThat(validator.normalizeEndpointPath(null)).isEqualTo("/mcp");
		assertThat(validator.normalizeEndpointPath("/api/v2/mcp")).isEqualTo("/api/v2/mcp");
	}

	@ParameterizedTest
	@ValueSource(strings = { "mcp", "//other.com/mcp", "/a//b", "/\\other.com", "\\mcp", "http://other.com/mcp",
			"/mcp?x=1", "/mcp#x", "/a/../b", "/./mcp", "/m cp", "/%zz" })
	void rejectsOtherEndpointPaths(String input) {
		assertInvalidUrl(() -> validator.normalizeEndpointPath(input));
	}

	@ParameterizedTest
	@ValueSource(strings = { "Authorization", "X-Api-Key" })
	void acceptsAuthHeaders(String name) {
		assertThatCode(() -> validator.checkAuthHeaderName(name)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Host", "Mcp-Session-Id", "MCP-Protocol-Version", "content-length", "Accept", "X Key",
			"X-Key:", "X-Key\r\nX-Other" })
	void rejectsReservedAndMalformedHeaders(String name) {
		assertThatExceptionOfType(AppException.class).isThrownBy(() -> validator.checkAuthHeaderName(name))
			.satisfies(ex -> assertThat(ex.getErrors()).singleElement()
				.returns("authHeaderName", error -> error.field()));
	}

	private static void assertInvalidUrl(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatExceptionOfType(AppException.class).isThrownBy(call)
			.returns(ErrorMessages.E007, AppException::getErrorMessage);
	}

}
