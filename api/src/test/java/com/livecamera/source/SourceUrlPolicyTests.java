package com.livecamera.source;

import java.net.URI;

import com.livecamera.TestProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

class SourceUrlPolicyTests {

	private final SourceUrlPolicy policy = new SourceUrlPolicy(TestProperties.withAllowlist());

	@ParameterizedTest
	@ValueSource(strings = { "rtsp://127.0.0.1/x", "http://localhost:9997/v3", "http://169.254.169.254/latest/meta-data",
			"rtsp://10.1.2.3/x", "rtsp://172.16.0.1/x", "rtsp://192.168.1.10/x", "rtsp://100.64.0.1/x",
			"rtsp://0.0.0.0/x", "rtsp://224.0.0.1/x", "http://2130706433/x", "http://[::1]/x",
			"http://[::ffff:127.0.0.1]/x", "http://[fd00::1]/x", "http://[fe80::1]/x", "http://[64:ff9b::a00:1]/x" })
	void refusesAddressesThatAreNotPublic(String url) {
		assertThatExceptionOfType(InvalidSourceException.class).isThrownBy(() -> policy.check(url))
			.withMessageContaining("private network");
	}

	@ParameterizedTest
	@ValueSource(strings = { "rtsp://8.8.8.8/x", "rtsps://8.8.8.8:322/x", "https://8.8.8.8/x.m3u8",
			"http://[2001:4860:4860::8888]/x.m3u8" })
	void acceptsPublicAddresses(String url) {
		assertThatNoException().isThrownBy(() -> policy.check(url));
	}

	@ParameterizedTest
	@CsvSource({ "file:///etc/passwd,must start with", "ftp://8.8.8.8/x,must start with", "camera,must start with",
			"rtsp:///x,no host name", "rtsp://a b/x,not a valid URL", "rtsp://user:p@ss@8.8.8.8/x,not a valid URL",
			"https://8.8.8.8/x#y,must not contain", "'',Enter the stream URL" })
	void explainsWhatIsWrong(String url, String message) {
		assertThatExceptionOfType(InvalidSourceException.class).isThrownBy(() -> policy.check(url))
			.withMessageContaining(message);
	}

	@Test
	void allowlistOpensOnlyWhatItNames() {
		SourceUrlPolicy open = new SourceUrlPolicy(TestProperties.withAllowlist("192.168.1.0/24", " Demo-Camera "));

		assertThatNoException().isThrownBy(() -> open.check("rtsp://192.168.1.10/x"));
		assertThatNoException().isThrownBy(() -> open.check("rtsp://demo-camera:8554/x"));
		assertThatExceptionOfType(InvalidSourceException.class).isThrownBy(() -> open.check("rtsp://192.168.2.10/x"));
		assertThatExceptionOfType(InvalidSourceException.class).isThrownBy(() -> open.check("http://127.0.0.1/x"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "rtsp://8.8.8.8/live?channel=1", "rtsp://bob:hunter2@8.8.8.8/live?channel=1",
			"RTSP://8.8.8.8:554/live?channel=1" })
	void recognisesTheSameStream(String url) {
		assertThat(SourceUrlPolicy.sameStream(URI.create("rtsp://eve:other@8.8.8.8/live?channel=1"), URI.create(url)))
			.isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "rtsp://8.8.8.8/live?channel=2", "rtsp://8.8.8.8/live", "rtsp://8.8.8.8/LIVE?channel=1",
			"rtsp://8.8.8.8:8554/live?channel=1", "rtsp://8.8.4.4/live?channel=1", "rtsps://8.8.8.8/live?channel=1" })
	void tellsDifferentStreamsApart(String url) {
		assertThat(SourceUrlPolicy.sameStream(URI.create("rtsp://8.8.8.8/live?channel=1"), URI.create(url))).isFalse();
	}

	@Test
	void displayHidesCredentialsAndQueryValues() {
		assertThat(SourceUrlPolicy.display(URI.create("rtsp://bob:hunter2@8.8.8.8:554/live/1?token=abc")))
			.isEqualTo("rtsp://8.8.8.8:554/live/1?...");
	}

}
