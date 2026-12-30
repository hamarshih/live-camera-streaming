package com.livecamera.supervisor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class ConnectionErrorsTests {

	/** Messages as MediaMTX really writes them. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "bad status code: 401 (Unauthorized) | rejected the username or password",
			"bad status code: 403 (Forbidden) | refused access", "bad status code: 404 | does not exist",
			"dial tcp 198.18.128.7:554: i/o timeout | did not answer in time",
			"dial tcp: lookup nowhere.example: no such host | could not be found",
			"dial tcp 192.0.2.1:554: connect: connection refused | refused the connection",
			"tls: failed to verify certificate: x509: certificate signed by unknown authority | not trusted",
			"EOF | closed the connection" })
	void explainsKnownErrors(String raw, String expected) {
		assertThat(ConnectionErrors.describe(raw)).contains(expected);
	}

	@Test
	void neverRepeatsAnAddress() {
		assertThat(ConnectionErrors.describe("Get \"rtsp://bob:hunter2@10.0.0.404/live\": something odd"))
			.startsWith("The stream could not be opened")
			.doesNotContain("hunter2", "bob");
	}

}
