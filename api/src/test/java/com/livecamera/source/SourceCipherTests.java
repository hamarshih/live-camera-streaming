package com.livecamera.source;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.livecamera.TestProperties;
import com.livecamera.security.Keys;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class SourceCipherTests {

	private static final String URL = "rtsp://bob:hunter2@camera.example.com/live";

	private final SourceCipher cipher = new SourceCipher(new Keys(TestProperties.withAllowlist()));

	private final UUID camera = UUID.randomUUID();

	@Test
	void restoresTheUrlAndNeverStoresItReadable() {
		byte[] stored = cipher.encrypt(camera, URL);

		assertThat(cipher.decrypt(camera, stored)).isEqualTo(URL);
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("hunter2", "camera.example.com");
		assertThat(cipher.encrypt(camera, URL)).isNotEqualTo(stored);
	}

	@Test
	void refusesValuesOfAnotherCameraOrAnotherSecret() {
		byte[] stored = cipher.encrypt(camera, URL);
		SourceCipher other = new SourceCipher(new Keys(TestProperties.withSecret("another-secret-that-is-only-for-tests")));

		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(UUID.randomUUID(), stored));
		assertThatIllegalStateException().isThrownBy(() -> other.decrypt(camera, stored));
	}

}
