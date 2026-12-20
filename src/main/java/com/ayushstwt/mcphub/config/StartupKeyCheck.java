package com.ayushstwt.mcphub.config;

import com.ayushstwt.mcphub.security.AesGcmSecretCipher;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * Refuses to start without usable keys. Runs as soon as the environment is ready, before the
 * application context exists, so nothing touches Docker Compose or the database first. It is
 * ordered after the logging setup so that the failure message is printed normally.
 */
public class StartupKeyCheck implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

	private static final String ADMIN_KEY_ACTION = "Set MCPHUB_ADMIN_API_KEY to a random value of at least 32 characters.";

	private static final String SECRET_KEY_ACTION = "Set MCPHUB_SECRET_KEY to 32 random bytes encoded as base64.";

	@Override
	public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
		check(event.getEnvironment());
	}

	void check(Environment environment) {
		if (!environment.getProperty("mcphub.startup-checks.enabled", Boolean.class, true)) {
			return;
		}
		String adminKey = environment.getProperty("mcphub.admin-api-key", "");
		if (adminKey.isBlank()) {
			throw new InvalidStartupKeyException("The admin API key is not set.", ADMIN_KEY_ACTION);
		}
		if (adminKey.length() < 32) {
			throw new InvalidStartupKeyException("The admin API key is too short.", ADMIN_KEY_ACTION);
		}
		String secretKey = environment.getProperty("mcphub.secret-key", "");
		if (secretKey.isBlank()) {
			throw new InvalidStartupKeyException("The secret encryption key is not set.", SECRET_KEY_ACTION);
		}
		if (AesGcmSecretCipher.decodeKey(secretKey).isEmpty()) {
			throw new InvalidStartupKeyException("The secret encryption key is not valid.", SECRET_KEY_ACTION);
		}
	}

	@Override
	public int getOrder() {
		return LoggingApplicationListener.DEFAULT_ORDER + 10;
	}

}
