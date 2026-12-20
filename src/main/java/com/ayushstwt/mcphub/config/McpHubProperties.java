package com.ayushstwt.mcphub.config;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/** The keys are checked by {@link StartupKeyCheck}, not by constraints, because binding errors print the value. */
@Validated
@ConfigurationProperties("mcphub")
public record McpHubProperties(
		String adminApiKey,
		String secretKey,
		@DefaultValue Docs docs,
		@DefaultValue Cors cors,
		@Valid @DefaultValue Registry registry) {

	/** Leaves out the keys. */
	@Override
	public String toString() {
		return "McpHubProperties[docs=" + docs + ", cors=" + cors + ", registry=" + registry + "]";
	}

	public record Docs(@Name("public") @DefaultValue("false") boolean isPublic) {
	}

	public record Cors(@DefaultValue List<String> allowedOrigins) {
	}

	public record Registry(
			@DefaultValue("false") boolean strict,
			@DefaultValue List<String> allowedHosts,
			@NotNull @DurationMin(millis = 1) @DefaultValue("5s") Duration connectTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("10s") Duration readTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("30s") Duration discoveryTimeout,
			@Min(1) @DefaultValue("20") int maxToolPages,
			@Min(1) @DefaultValue("500") int maxToolsPerServer,
			@NotNull @DefaultValue("2MB") DataSize maxResponseSize,
			@Min(1) @DefaultValue("4000") int maxDescriptionLength) {
	}

}
