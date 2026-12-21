package com.ayushstwt.mcphub;

import java.util.HashMap;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.LoggerFactory;

import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.core.env.StandardEnvironment;

/**
 * Puts all log levels back after a test class. They belong to the JVM, not to the application
 * context, so a level set with {@code logging.level.*} would also apply to every later test class.
 */
public class RestoreLogLevels implements BeforeAllCallback, AfterAllCallback {

	private final Map<String, Level> levels = new HashMap<>();

	@Override
	public void beforeAll(ExtensionContext context) {
		// Until the first application starts, Logback logs everything at DEBUG. Without this, that
		// would be the level to go back to. Does nothing if logging is already set up.
		LoggingSystem system = LoggingSystem.get(getClass().getClassLoader());
		system.beforeInitialize();
		system.initialize(new LoggingInitializationContext(new StandardEnvironment()), null, null);

		loggers().getLoggerList().forEach(logger -> levels.put(logger.getName(), logger.getLevel()));
	}

	@Override
	public void afterAll(ExtensionContext context) {
		// A logger that is new has no level of its own, which is what null means.
		loggers().getLoggerList().forEach(logger -> logger.setLevel(levels.get(logger.getName())));
	}

	private static LoggerContext loggers() {
		return ((Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME)).getLoggerContext();
	}

}
