package com.livecamera.supervisor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import com.livecamera.AppProperties;
import com.livecamera.FakeMediaServer;
import com.livecamera.TestProperties;
import com.livecamera.camera.Camera;
import com.livecamera.camera.StreamState;
import com.livecamera.camera.StreamStatus;
import com.livecamera.media.MediaNodes;
import com.livecamera.security.Keys;
import com.livecamera.source.SourceCipher;
import com.livecamera.source.SourceUrlPolicy;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StreamSupervisorTests {

	private static final String URL = "rtsp://bob:hunter2@8.8.8.8/live";

	private final AppProperties properties = TestProperties.withNodes("media-1", "media-2");

	private final SourceCipher cipher = new SourceCipher(new Keys(properties));

	private final FakeMediaServer media = new FakeMediaServer();

	private final MediaNodes nodes = new MediaNodes(properties);

	private Instant now = Instant.parse("2026-01-01T00:00:00Z");

	private final StreamSupervisor supervisor = new StreamSupervisor(media, nodes, new SourceUrlPolicy(properties),
			cipher, properties, new Clock() {
				@Override
				public Instant instant() {
					return now;
				}

				@Override
				public ZoneOffset getZone() {
					return ZoneOffset.UTC;
				}

				@Override
				public Clock withZone(ZoneId zone) {
					return this;
				}
			}, new SimpleMeterRegistry());

	private Camera camera = camera(URL, true);

	private Camera camera(String url, boolean running) {
		UUID id = UUID.randomUUID();
		return new Camera(id, "Camera", cipher.encrypt(id, url), "rtsp://8.8.8.8/live", "RTSP", running, 0, now,
				StreamState.stopped(now));
	}

	private StreamState advance(Duration elapsed) {
		now = now.plus(elapsed);
		camera = supervisor.advance(camera);
		return camera.state();
	}

	private StreamState advance() {
		return advance(Duration.ofSeconds(1));
	}

	private void goLive() {
		advance();
		media.answer(FakeMediaServer.receiving(1000));
		assertThat(advance().status()).isEqualTo(StreamStatus.LIVE);
	}

	@Test
	void isLiveOnlyOnceVideoArrives() {
		assertThat(advance().status()).isEqualTo(StreamStatus.CONNECTING);
		assertThat(media.streams).containsValue(URL);
		assertThat(advance().status()).isEqualTo(StreamStatus.CONNECTING);

		media.answer(FakeMediaServer.receiving(1000));
		assertThat(advance().status()).isEqualTo(StreamStatus.LIVE);
		media.answer(FakeMediaServer.receiving(126_000));
		StreamState state = advance();
		assertThat(state.video().bitrateKbps()).isEqualTo(1000);
		assertThat(state.video().height()).isEqualTo(720);
	}

	@Test
	void retriesWithTheReasonAfterAnError() {
		advance();
		media.answer(FakeMediaServer.failed("bad status code: 404"));
		StreamState failed = advance();

		assertThat(failed.status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(failed.detail()).contains("does not exist");
		assertThat(failed.attempt()).isEqualTo(1);
		assertThat(media.streams).isEmpty();

		assertThat(advance(Duration.ofMillis(100)).status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(advance(Duration.ofSeconds(2)).status()).isEqualTo(StreamStatus.CONNECTING);
	}

	@Test
	void givesUpOnACameraThatStaysSilent() {
		advance();
		assertThat(advance(Duration.ofSeconds(19)).status()).isEqualTo(StreamStatus.CONNECTING);
		assertThat(advance().status()).isEqualTo(StreamStatus.RECONNECTING);
	}

	@Test
	void reconnectsWhenALiveCameraStopsSending() {
		goLive();
		assertThat(advance(Duration.ofSeconds(19)).status()).isEqualTo(StreamStatus.LIVE);
		StreamState stalled = advance();
		assertThat(stalled.status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(stalled.detail()).contains("stopped sending video");
	}

	@Test
	void reconnectsWhenTheMediaServerForgetsTheStream() {
		goLive();
		media.streams.clear();
		StreamState state = advance();
		assertThat(state.status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(state.detail()).contains("restarted");
	}

	@Test
	void movesToAnotherMediaServerWhenItsOwnIsDown() {
		goLive();
		String first = camera.state().node();
		media.unreachable.add(first);

		assertThat(advance().status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(advance(Duration.ofSeconds(2)).status()).isEqualTo(StreamStatus.CONNECTING);
		assertThat(camera.state().node()).isNotEqualTo(first);
	}

	@Test
	void forgetsFailuresOnlyAfterAStableConnection() {
		advance();
		media.answer(FakeMediaServer.failed("EOF"));
		advance();
		media.answer(FakeMediaServer.receiving(1));
		advance(Duration.ofSeconds(2));
		advance();
		media.answer(FakeMediaServer.receiving(2));
		assertThat(advance(Duration.ofSeconds(15)).attempt()).isEqualTo(1);
		media.answer(FakeMediaServer.receiving(3));
		StreamState stable = advance(Duration.ofSeconds(15));
		assertThat(stable.attempt()).isZero();
		assertThat(stable.reconnects()).isEqualTo(1);
	}

	@Test
	void stopsAndRemovesTheStream() {
		goLive();
		camera = new Camera(camera.id(), camera.name(), camera.encryptedSource(), camera.displaySource(),
				camera.protocol(), false, 0, now, camera.state());
		assertThat(advance().status()).isEqualTo(StreamStatus.STOPPED);
		assertThat(media.streams).isEmpty();
	}

	@Test
	void checksTheAddressAgainOnEveryConnection() {
		camera = camera("rtsp://10.0.0.1/live", true);
		StreamState state = advance();
		assertThat(state.status()).isEqualTo(StreamStatus.RECONNECTING);
		assertThat(state.detail()).contains("private network");
		assertThat(media.streams).isEmpty();
	}

}
