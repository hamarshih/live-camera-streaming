package com.livecamera.supervisor;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Explains media server errors in plain words. */
final class ConnectionErrors {

	private static final Map<String, String> MESSAGES = new LinkedHashMap<>();
	static {
		MESSAGES.put("401", "The camera rejected the username or password.");
		MESSAGES.put("403", "The camera refused access to this stream.");
		MESSAGES.put("404", "The camera is reachable, but this stream does not exist.");
		MESSAGES.put("no such host", "The host name could not be found.");
		MESSAGES.put("connection refused", "The camera refused the connection.");
		MESSAGES.put("no route to host", "The camera's network is not reachable.");
		MESSAGES.put("network is unreachable", "The camera's network is not reachable.");
		MESSAGES.put("timeout", "The camera did not answer in time.");
		MESSAGES.put("timed out", "The camera did not answer in time.");
		MESSAGES.put("deadline exceeded", "The camera did not answer in time.");
		MESSAGES.put("certificate", "The camera's security certificate is not trusted.");
		MESSAGES.put("eof", "The camera closed the connection.");
		MESSAGES.put("connection reset", "The camera closed the connection.");
	}

	private static final int MAX_LENGTH = 200;

	private ConnectionErrors() {
	}

	static String describe(String raw) {
		// URLs go first: they can contain passwords, and digits that look like a status code.
		String safe = raw.replaceAll("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+", "[address]");
		String lower = safe.toLowerCase(Locale.ROOT);
		for (Map.Entry<String, String> entry : MESSAGES.entrySet()) {
			if (lower.matches("(?s).*\\b" + entry.getKey() + "\\b.*")) {
				return entry.getValue();
			}
		}
		return "The stream could not be opened: " + safe.substring(0, Math.min(safe.length(), MAX_LENGTH));
	}

}
