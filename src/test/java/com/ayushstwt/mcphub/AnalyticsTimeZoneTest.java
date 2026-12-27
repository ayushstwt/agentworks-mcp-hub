package com.ayushstwt.mcphub;

import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** The same numbers with the JVM and the database sessions five and a half hours ahead of UTC. */
@ExtendWith(AnalyticsTimeZoneTest.Kolkata.class)
@TestPropertySource(properties = "spring.datasource.hikari.connection-init-sql=set time zone 'Asia/Kolkata'")
class AnalyticsTimeZoneTest extends AnalyticsTest {

	@Test
	void theTimeZoneIsReallyDifferent() {
		assertThat(TimeZone.getDefault().getID()).isEqualTo("Asia/Kolkata");
		assertThat(jdbc.queryForObject("show time zone", String.class)).isEqualTo("Asia/Kolkata");
		assertThat(jdbc.queryForObject("select cast(cast(started_at as date) as text) from agent_run where id = 9003",
				String.class))
			.as("a day in the time zone of the session").isEqualTo("2001-03-03");
	}

	/** The time zone belongs to the JVM, so it is put back for the other test classes. */
	static class Kolkata implements BeforeAllCallback, AfterAllCallback {

		private TimeZone before;

		@Override
		public void beforeAll(ExtensionContext context) {
			before = TimeZone.getDefault();
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
		}

		@Override
		public void afterAll(ExtensionContext context) {
			TimeZone.setDefault(before);
		}

	}

}
