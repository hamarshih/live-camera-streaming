package com.livecamera.supervisor;

import java.time.Duration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffTests {

	private final Backoff backoff = new Backoff(Duration.ofSeconds(2), Duration.ofSeconds(60));

	@ParameterizedTest
	@CsvSource({ "1,2", "2,4", "3,8", "5,32", "6,60", "1000,60" })
	void doublesUpToTheMaximumMinusAtMostAFifth(int failures, int seconds) {
		Duration full = Duration.ofSeconds(seconds);
		assertThat(backoff.delay(failures)).isBetween(full.multipliedBy(4).dividedBy(5), full);
	}

}
