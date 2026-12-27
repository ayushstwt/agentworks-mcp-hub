package com.ayushstwt.mcphub.service;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.config.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** The schedule and the messages at startup, without a database. */
@ExtendWith(OutputCaptureExtension.class)
class RetentionSweeperTest {

	private final RetentionService service = mock(RetentionService.class);

	private final ApplicationContextRunner context = new ApplicationContextRunner()
		.withUserConfiguration(Config.class)
		.withBean(RetentionService.class, () -> service)
		.withPropertyValues("mcphub.retention.sweep-interval=1h");

	/** A sweep takes longer than the interval, and there are enough threads for a second one. */
	@Test
	void aSweepNeverOverlapsItself() {
		AtomicInteger running = new AtomicInteger();
		AtomicInteger mostAtOnce = new AtomicInteger();
		CountDownLatch sweeps = new CountDownLatch(2);
		doAnswer(call -> {
			mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
			try {
				Thread.sleep(2500);
			}
			finally {
				running.decrementAndGet();
				sweeps.countDown();
			}
			return null;
		}).when(service).sweep();

		context.withPropertyValues("mcphub.retention.sweep-interval=1s").run(started -> {
			assertThat(sweeps.await(30, TimeUnit.SECONDS)).as("two sweeps are over").isTrue();
			assertThat(mostAtOnce).hasValue(1);
		});
	}

	@Test
	void theFirstSweepIsOneIntervalAfterTheStart() {
		context.withPropertyValues("mcphub.retention.sweep-interval=2h").run(started -> {
			assertThat(started.getBean(ScheduledTaskHolder.class).getScheduledTasks()).singleElement()
				.satisfies(scheduled -> assertThat(scheduled.getTask()).isInstanceOfSatisfying(FixedDelayTask.class,
						task -> assertThat(task).returns(Duration.ofHours(2), FixedDelayTask::getIntervalDuration)
							.returns(Duration.ofHours(2), FixedDelayTask::getInitialDelayDuration)));
			publishReady(started.getSourceApplicationContext());
			verifyNoInteractions(service);
		});
	}

	@Test
	void tellsAtStartupThatRetentionIsOn(CapturedOutput output) {
		context.withPropertyValues("mcphub.retention.runs-days=90", "mcphub.retention.batch-size=150")
			.run(started -> publishReady(started.getSourceApplicationContext()));

		assertThat(output).containsOnlyOnce("Retention is on: runs are deleted after 90 days, in batches of 150")
			.doesNotContain("Retention is off");
	}

	@Test
	void tellsAtStartupThatRetentionIsOff(CapturedOutput output) {
		context.run(started -> publishReady(started.getSourceApplicationContext()));

		assertThat(output).containsOnlyOnce("Retention is off: runs are kept forever")
			.doesNotContain("Retention is on");
	}

	private static void publishReady(ConfigurableApplicationContext started) {
		started.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], started, Duration.ZERO));
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(McpHubProperties.class)
	@Import({ SchedulingConfig.class, RetentionSweeper.class })
	static class Config {

		@Bean
		ThreadPoolTaskScheduler taskScheduler() {
			ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
			scheduler.setPoolSize(3);
			return scheduler;
		}

	}

}
