package com.viescloud.hearth.identity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.viescloud.hearth.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Slows down guessing of passwords and codes. Failures are counted per key within a sliding window;
 * once the limit is reached, further attempts for that key are refused until old failures age out.
 * Counts are kept in memory, which is enough while Hearth runs as a single instance.
 */
@Component
public class AttemptLimiter {

	public static final int MAX_FAILURES = 5;

	public static final Duration WINDOW = Duration.ofMinutes(15);

	private static final int MAX_TRACKED_KEYS = 10_000;

	private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

	private final Clock clock = Clock.systemUTC();

	/** Throws when the key has used up its attempts. */
	public void check(String key) {
		check(key, MAX_FAILURES);
	}

	/** As {@link #check(String)}, with a different limit for keys shared by many people. */
	public void check(String key, int maxFailures) {
		Deque<Instant> recent = this.failures.get(key);
		if (recent == null) {
			return;
		}
		synchronized (recent) {
			prune(recent);
			if (recent.size() >= maxFailures) {
				throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "too-many-attempts",
						"Too many failed attempts. Wait a few minutes and try again.");
			}
		}
	}

	public void recordFailure(String key) {
		if (this.failures.size() >= MAX_TRACKED_KEYS) {
			this.failures.values().removeIf(recent -> {
				synchronized (recent) {
					prune(recent);
					return recent.isEmpty();
				}
			});
		}
		Deque<Instant> recent = this.failures.computeIfAbsent(key, ignored -> new ArrayDeque<>());
		synchronized (recent) {
			recent.addLast(this.clock.instant());
		}
	}

	public void recordSuccess(String key) {
		this.failures.remove(key);
	}

	public void reset() {
		this.failures.clear();
	}

	private void prune(Deque<Instant> recent) {
		Instant cutoff = this.clock.instant().minus(WINDOW);
		while (!recent.isEmpty() && recent.peekFirst().isBefore(cutoff)) {
			recent.removeFirst();
		}
	}

}
