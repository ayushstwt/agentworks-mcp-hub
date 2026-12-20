package com.ayushstwt.mcphub.run;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class RedactorTest {

	private final Redactor redactor = new Redactor(
			Arrays.asList("Bearer dummy-token-12345", "dummy\"quoted\\key", "short", null, ""));

	@Test
	void removesKnownSecretsAlsoWithoutTheirSchemeAndInJson() {
		assertThat(redactor.redact("a Bearer dummy-token-12345 b dummy-token-12345 c"))
			.isEqualTo("a [redacted] b [redacted] c");
		assertThat(redactor.redact("{\"x\":\"dummy\\\"quoted\\\\key\"} dummy\"quoted\\key"))
			.isEqualTo("{\"x\":\"[redacted]\"} [redacted]");
	}

	@Test
	void ignoresValuesThatAreTooShortToBeSecrets() {
		assertThat(redactor.redact("a short text")).isEqualTo("a short text");
	}

	@ParameterizedTest
	@ValueSource(strings = { "gsk_FAKEFAKEFAKEFAKEFAKE", "sk-proj-FAKEFAKEFAKEFAKE", "ghp_FAKEFAKEFAKEFAKEFAKEFAKE",
			"AKIAFAKEFAKEFAKEFAKE", "eyJGQUtFRkFL.RkFLRUZBS0U.RkFLRQ", "Bearer FAKEFAKEFAKE",
			"password=FAKEFAKE", "\"api_key\": \"FAKEFAKE\"", "{\\\"token\\\": \\\"FAKEFAKE\\\"}",
			"-----BEGIN RSA PRIVATE KEY-----\nRkFLRQ==\n-----END RSA PRIVATE KEY-----" })
	void removesCommonKindsOfCredentials(String credential) {
		assertThat(redactor.redact("x " + credential + " y")).startsWith("x ")
			.endsWith(" y")
			.contains("[redacted]")
			.doesNotContain("FAKEFAKE", "RkFLR");
	}

	@Test
	void keepsOrdinaryText() {
		String text = "17 + 25 = 42; the token count is 12, {\"a\":17,\"b\":25}";

		assertThat(redactor.redact(text)).isEqualTo(text);
		assertThat(redactor.redact(null)).isNull();
	}

	@Test
	void cutsAfterRedactingAndNeverInsideACharacter() {
		assertThat(redactor.redact("dummy-token-12345 tail", 12)).isEqualTo("[redacted] t");
		assertThat(new Redactor(List.of()).redact("ab\uD83D\uDE00", 3)).isEqualTo("ab");
		assertThat(redactor.redact("a\u0000b", 10)).isEqualTo("ab");
	}

}
