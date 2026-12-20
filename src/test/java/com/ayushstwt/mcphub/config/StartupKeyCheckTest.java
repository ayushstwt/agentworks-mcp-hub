package com.ayushstwt.mcphub.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import com.ayushstwt.mcphub.McpHubApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@ExtendWith(OutputCaptureExtension.class)
class StartupKeyCheckTest {

	private static final String ADMIN_KEY = "dummy-admin-key-for-tests-0123456789";

	private static final String SECRET_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

	@Test
	void acceptsValidKeys() {
		assertThatCode(() -> new StartupKeyCheck().check(environment(ADMIN_KEY, SECRET_KEY)))
			.doesNotThrowAnyException();
	}

	/** Runs the real application; nothing is available that it could connect to. */
	@ParameterizedTest
	@CsvSource({ "'', " + SECRET_KEY + ", The admin API key is not set.",
			"dummy-short-key, " + SECRET_KEY + ", The admin API key is too short.",
			ADMIN_KEY + ", '', The secret encryption key is not set.",
			ADMIN_KEY + ", dummy-not-base64!, The secret encryption key is not valid.",
			ADMIN_KEY + ", ZHVtbXktc2hvcnQta2V5, The secret encryption key is not valid." })
	void refusesToStartWithAClearMessage(String adminKey, String secretKey, String message, CapturedOutput output) {
		assertThatExceptionOfType(InvalidStartupKeyException.class).isThrownBy(() -> SpringApplication
			.run(McpHubApplication.class, "--mcphub.admin-api-key=" + adminKey, "--mcphub.secret-key=" + secretKey));

		assertThat(output).contains("APPLICATION FAILED TO START", message).doesNotContain("\tat ");
		Stream.of(adminKey, secretKey).filter(key -> !key.isEmpty()).forEach(key -> assertThat(output).doesNotContain(key));
	}

	@Test
	void aTestProfileAloneDoesNotSkipTheChecks() {
		MockEnvironment environment = environment("", "");
		environment.setActiveProfiles("test");

		assertThatExceptionOfType(InvalidStartupKeyException.class)
			.isThrownBy(() -> new StartupKeyCheck().check(environment));
	}

	@Test
	void onlyTheExplicitPropertySkipsTheChecksAndItIsNotPackaged() throws IOException {
		MockEnvironment environment = environment("", "");
		environment.setProperty("mcphub.startup-checks.enabled", "false");
		assertThatCode(() -> new StartupKeyCheck().check(environment)).doesNotThrowAnyException();

		try (Stream<Path> files = Files.walk(Path.of("src/main/resources"))) {
			assertThat(files.filter(Files::isRegularFile))
				.allSatisfy(file -> assertThat(file).content().doesNotContain("startup-checks"));
		}
	}

	private static MockEnvironment environment(String adminKey, String secretKey) {
		return new MockEnvironment().withProperty("mcphub.admin-api-key", adminKey)
			.withProperty("mcphub.secret-key", secretKey);
	}

}
