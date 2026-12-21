package com.ayushstwt.mcphub.run;

import java.util.Map;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Text as it is shown to an approver. Redacted, and with everything escaped that is invisible or
 * could make the text look different from what it is.
 *
 * @param redacted whether the approver does not see everything
 */
public record ArgumentsDisplay(String text, boolean redacted) {

	/** Rejects repeated keys, of which a reader could notice the wrong one. */
	private static final JsonMapper STRICT = JsonMapper
		.builder(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.build();

	private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {
	};

	public static ArgumentsDisplay of(String arguments, Redactor redactor) {
		String original = arguments == null || arguments.isBlank() ? "{}" : arguments;
		String redacted = redactor.redact(original);
		return new ArgumentsDisplay(escape(redacted), !redacted.equals(original));
	}

	/** Whether the arguments are one JSON object that can be read in only one way. */
	static boolean isClear(String arguments) {
		if (arguments == null || arguments.isBlank()) {
			return true;
		}
		try {
			return STRICT.readValue(arguments, OBJECT) != null;
		}
		catch (JacksonException ex) {
			return false;
		}
	}

	/** Writes control, zero-width, bidirectional and other invisible characters as in JSON. */
	public static String escape(String text) {
		StringBuilder result = new StringBuilder(text.length());
		text.codePoints().forEach(point -> {
			if (isVisible(point)) {
				result.appendCodePoint(point);
			}
			else {
				for (char unit : Character.toChars(point)) {
					result.append(String.format("\\u%04x", (int) unit));
				}
			}
		});
		return result.toString();
	}

	private static boolean isVisible(int point) {
		return switch (Character.getType(point)) {
			// FORMAT has the zero-width and the bidirectional characters.
			case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
					Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED ->
				false;
			case Character.SPACE_SEPARATOR -> point == ' ';
			default -> !isBlankLetter(point);
		};
	}

	/** Characters that count as letters, marks or symbols although they show nothing. */
	private static boolean isBlankLetter(int point) {
		return point == 0x034F || point == 0x115F || point == 0x1160 || point == 0x17B4 || point == 0x17B5
				|| (point >= 0x180B && point <= 0x180F) || point == 0x2800 || point == 0x3164
				|| (point >= 0xFE00 && point <= 0xFE0F) || point == 0xFFA0
				|| (point >= 0xE0100 && point <= 0xE01EF);
	}

}
