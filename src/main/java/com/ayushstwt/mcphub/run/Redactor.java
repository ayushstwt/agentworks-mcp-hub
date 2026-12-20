package com.ayushstwt.mcphub.run;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

/**
 * Removes known secrets and common kinds of credentials from text. A secret that is encoded or
 * split into parts is not recognized.
 */
public final class Redactor {

	private static final String REDACTED = "[redacted]";

	private static final int MIN_SECRET_LENGTH = 8;

	private static final List<Pattern> WHOLE = Stream
		.of("(?s)-----BEGIN [A-Z ]*PRIVATE KEY-----.*?(?:-----END [A-Z ]*PRIVATE KEY-----|\\z)",
				"\\beyJ[\\w-]{8,}\\.[\\w-]{8,}\\.[\\w-]*", "\\b(?:gsk|sk|pk|rk)[_-][\\w-]{16,}",
				"\\bgh[pousr]_\\w{20,}", "\\bgithub_pat_\\w{20,}", "\\bglpat-[\\w-]{16,}", "\\bxox[a-z]-[\\w-]{10,}",
				"\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b", "\\bAIza[\\w-]{30,}")
		.map(Pattern::compile)
		.toList();

	/** Here only the part after the name is removed. */
	private static final List<Pattern> NAMED = Stream
		.of("(?i)(\\b(?:bearer|basic)\\s+)[\\w.~+/=-]{8,}",
				"(?i)((?:password|passwd|secret|token|api[_-]?key)\\\\?[\"']?\\s*[:=]\\s*\\\\?[\"']?)[^\\s\"',;}\\\\]{6,}")
		.map(Pattern::compile)
		.toList();

	private final List<String> secrets;

	/** @param secrets header values count as a whole and without their scheme, such as "Bearer" */
	public Redactor(Collection<String> secrets) {
		this.secrets = secrets.stream()
			.filter(Objects::nonNull)
			.flatMap(secret -> Stream.of(secret, secret.substring(secret.lastIndexOf(' ') + 1)))
			.flatMap(secret -> Stream.of(secret, escaped(secret)))
			.filter(secret -> secret.length() >= MIN_SECRET_LENGTH)
			.distinct()
			// A secret that contains another one has to go first.
			.sorted(Comparator.comparingInt(String::length).reversed())
			.toList();
	}

	/** Also removes NUL characters, which Postgres cannot store. */
	public String redact(String text) {
		if (text == null) {
			return null;
		}
		String result = text.replace("\u0000", "");
		for (String secret : secrets) {
			result = result.replace(secret, REDACTED);
		}
		for (Pattern pattern : WHOLE) {
			result = pattern.matcher(result).replaceAll(REDACTED);
		}
		for (Pattern pattern : NAMED) {
			result = pattern.matcher(result).replaceAll("$1" + REDACTED);
		}
		return result;
	}

	/** Cuts after redacting, so that no part of a secret is left at the end. */
	public String redact(String text, int limit) {
		String result = redact(text);
		if (result == null || result.length() <= limit) {
			return result;
		}
		// Do not cut a surrogate pair in half.
		return result.substring(0, Character.isHighSurrogate(result.charAt(limit - 1)) ? limit - 1 : limit);
	}

	/** The secret as it looks inside a JSON string. */
	private static String escaped(String secret) {
		String json = JsonMapper.shared().writeValueAsString(secret);
		return json.substring(1, json.length() - 1);
	}

}
