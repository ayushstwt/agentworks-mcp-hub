package com.ayushstwt.mcphub.run;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ArgumentsDisplayTest {

	private final Redactor redactor = new Redactor(List.of("dummy-secret-1"));

	@ParameterizedTest
	@ValueSource(ints = { 0x00, 0x07, 0x09, 0x0A, 0x1B, 0x7F, 0x85, 0xA0, 0xAD, 0x034F, 0x061C, 0x115F, 0x180E, 0x2003,
			0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x2028, 0x2029, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2060,
			0x2066, 0x2067, 0x2068, 0x2069, 0x2800, 0x3164, 0xE000, 0xFE0F, 0xFEFF })
	void invisibleCharactersAreEscaped(int point) {
		assertThat(ArgumentsDisplay.escape("a" + Character.toString(point) + "b"))
			.isEqualTo("a\\u%04xb".formatted(point));
	}

	@Test
	void invisibleCharactersOutsideTheBasicPlaneAreEscapedToo() {
		assertThat(ArgumentsDisplay.escape(Character.toString(0xE0041))).isEqualTo("\\udb40\\udc41");
	}

	@Test
	void visibleTextStaysAsItIs() {
		String text = "{\"a\": \"Grüße, नमस्ते 你好 😀 \\n\", \"b\": 1.50}";

		assertThat(ArgumentsDisplay.of(text, redactor)).isEqualTo(new ArgumentsDisplay(text, false));
	}

	@Test
	void redactionIsMarked() {
		ArgumentsDisplay display = ArgumentsDisplay.of("{\"key\":\"dummy-secret-1\"}", redactor);

		assertThat(display).isEqualTo(new ArgumentsDisplay("{\"key\":\"[redacted]\"}", true));
	}

	@Test
	void missingArgumentsAreAnEmptyObject() {
		assertThat(ArgumentsDisplay.of(null, redactor).text()).isEqualTo("{}");
		assertThat(ApprovalBinding.argumentsHash(" ")).isEqualTo(ApprovalBinding.argumentsHash("{}"));
		assertThat(ApprovalBinding.argumentsHash("{ }")).isNotEqualTo(ApprovalBinding.argumentsHash("{}"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"a\":1,\"a\":2}", "{\"x\":{\"a\":1,\"a\":2}}", "{} {}", "[]", "null", "{\"a\":", "x" })
	void unclearArgumentsAreRecognized(String arguments) {
		assertThat(ArgumentsDisplay.isClear(arguments)).isFalse();
	}

	@Test
	void anObjectIsClear() {
		assertThat(ArgumentsDisplay.isClear("{\"a\":{\"b\":1},\"b\":[1]}")).isTrue();
		assertThat(ArgumentsDisplay.isClear("")).isTrue();
	}

}
