package com.ayushstwt.mcphub.service;

import com.ayushstwt.mcphub.config.McpHubProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes old runs at fixed intervals. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RetentionSweeper {

	private final RetentionService retentionService;

	private final McpHubProperties properties;

	@EventListener(ApplicationReadyEvent.class)
	void logSettings() {
		McpHubProperties.Retention limits = properties.retention();
		if (limits.enabled()) {
			log.info("Retention is on: runs are deleted after {} days, in batches of {}", limits.runsDays(),
					limits.batchSize());
		}
		else {
			log.info("Retention is off: runs are kept forever");
		}
	}

	/**
	 * Not at startup, which leaves time to look at the preview first. The delay counts from the end of
	 * a sweep, so two sweeps never overlap.
	 */
	@Scheduled(fixedDelayString = "${mcphub.retention.sweep-interval}",
			initialDelayString = "${mcphub.retention.sweep-interval}")
	void sweep() {
		retentionService.sweep();
	}

}
