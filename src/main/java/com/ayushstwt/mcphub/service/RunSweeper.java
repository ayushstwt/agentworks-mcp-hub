package com.ayushstwt.mcphub.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cleans up at startup and at fixed intervals. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RunSweeper {

	private final AgentRunService runService;

	private final ApprovalService approvalService;

	@EventListener(ApplicationReadyEvent.class)
	void sweepAtStartup() {
		sweepRuns();
		sweepApprovals();
	}

	/** Ends runs that a crash or a restart cut off. */
	@Scheduled(fixedDelayString = "${mcphub.runs.sweep-interval}",
			initialDelayString = "${mcphub.runs.sweep-interval}")
	void sweepRuns() {
		guarded(runService::failInterruptedRuns);
	}

	/** Ends paused runs whose time is up and goes on with those that only wait for a free slot. */
	@Scheduled(fixedDelayString = "${mcphub.approvals.sweep-interval}",
			initialDelayString = "${mcphub.approvals.sweep-interval}")
	void sweepApprovals() {
		guarded(approvalService::expireOverdue);
		guarded(runService::resumeReady);
	}

	/** Messages of database errors can contain content, so only the type is logged. */
	private static void guarded(Runnable sweep) {
		try {
			sweep.run();
		}
		catch (RuntimeException ex) {
			log.error("A sweep failed: {}", ex.getClass().getName());
		}
	}

}
