package com.livecamera.supervisor;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Doubles the delay after each failure up to a maximum. Up to a fifth is taken off at random
 * so that cameras which failed together do not all come back at the same moment.
 */
record Backoff(Duration initial, Duration max) {

	private static final int MAX_DOUBLINGS = 20;

	Duration delay(int failures) {
		long doubled = initial.toMillis() << Math.clamp(failures - 1, 0, MAX_DOUBLINGS);
		long capped = Math.min(doubled, max.toMillis());
		return Duration.ofMillis(capped - ThreadLocalRandom.current().nextLong(capped / 5 + 1));
	}

}
