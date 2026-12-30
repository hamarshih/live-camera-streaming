package com.livecamera.security;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** Slows down password guessing: five wrong passwords block an address for a minute. */
class LoginThrottle extends OncePerRequestFilter {

	static final int MAX_FAILURES = 5;

	private static final Duration WINDOW = Duration.ofMinutes(1);

	private static final int MAX_TRACKED = 10_000;

	private record Failures(int count, Instant last) {
	}

	private final ConcurrentHashMap<String, Failures> failures = new ConcurrentHashMap<>();

	private final RequestMatcher login;

	private final Clock clock;

	LoginThrottle(String loginPath, Clock clock) {
		this.login = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, loginPath);
		this.clock = clock;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !login.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Failures known = failures.get(request.getRemoteAddr());
		if (known != null && known.count() >= MAX_FAILURES && !expired(known)) {
			response.setHeader("Retry-After", String.valueOf(WINDOW.toSeconds()));
			response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
			return;
		}
		chain.doFilter(request, response);
	}

	void failed(HttpServletRequest request) {
		if (failures.size() >= MAX_TRACKED) {
			failures.values().removeIf(this::expired);
		}
		failures.merge(request.getRemoteAddr(), new Failures(1, clock.instant()),
				(old, one) -> expired(old) ? one : new Failures(old.count() + 1, one.last()));
	}

	void succeeded(HttpServletRequest request) {
		failures.remove(request.getRemoteAddr());
	}

	private boolean expired(Failures entry) {
		return entry.last().plus(WINDOW).isBefore(clock.instant());
	}

}
