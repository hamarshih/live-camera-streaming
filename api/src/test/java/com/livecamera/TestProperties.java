package com.livecamera;

import java.time.Duration;
import java.util.List;

public final class TestProperties {

	public static final String SECRET = "a-secret-that-is-only-used-in-tests";

	private TestProperties() {
	}

	public static AppProperties withAllowlist(String... allowlist) {
		return create(SECRET, List.of(allowlist), List.of("media-1"));
	}

	public static AppProperties withNodes(String... nodes) {
		return create(SECRET, List.of(), List.of(nodes));
	}

	public static AppProperties withSecret(String secret) {
		return create(secret, List.of(), List.of("media-1"));
	}

	private static AppProperties create(String secret, List<String> allowlist, List<String> nodes) {
		return new AppProperties(secret, 50, allowlist,
				new AppProperties.Users("admin", "admin-password", "viewer", "viewer-password"),
				new AppProperties.Media(nodes, "http://{node}:9997", Duration.ofHours(1)),
				new AppProperties.Supervisor(Duration.ofSeconds(20), Duration.ofSeconds(20), Duration.ofSeconds(30),
						Duration.ofSeconds(2), Duration.ofSeconds(60), 50));
	}

}
