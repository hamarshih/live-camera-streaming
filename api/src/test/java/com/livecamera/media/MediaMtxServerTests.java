package com.livecamera.media;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Predicate;

import com.livecamera.AppProperties;
import com.livecamera.TestProperties;
import com.livecamera.security.Keys;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against a real MediaMTX, because only that shows what its answers mean. */
@Testcontainers
class MediaMtxServerTests {

	private static final String NODE = "localhost";

	@Container
	private static final GenericContainer<?> mediamtx = new GenericContainer<>("bluenviron/mediamtx:1.23.0-ffmpeg")
		.withExposedPorts(9997)
		.withCopyToContainer(Transferable.of("""
				api: yes
				authInternalUsers:
				  - user: any
				    permissions: [{ action: api }, { action: publish }, { action: read }]
				paths:
				  camera:
				    runOnInit: >
				      ffmpeg -loglevel error -re -f lavfi -i testsrc2=size=640x360:rate=10
				      -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 10
				      -f rtsp -rtsp_transport tcp rtsp://localhost:8554/camera
				    runOnInitRestart: yes
				"""), "/mediamtx.yml");

	private final MediaServer server = create();

	private static MediaServer create() {
		AppProperties base = TestProperties.withNodes(NODE);
		AppProperties properties = new AppProperties(base.secret(), base.maxCameras(), List.of(), base.users(),
				new AppProperties.Media(List.of(NODE), "http://{node}:" + mediamtx.getMappedPort(9997),
						Duration.ofHours(1)),
				base.supervisor());
		return new MediaMtxServer(RestClient.builder(), properties,
				new MediaTokens(new Keys(properties), properties, Clock.systemUTC()));
	}

	@Test
	void reportsAWorkingCameraOnceVideoArrives() throws InterruptedException {
		server.add(NODE, "cam-good", "rtsp://localhost:8554/camera");

		MediaServer.Status first = await("cam-good", MediaServer.Status::receiving);
		assertThat(first.codec()).isEqualTo("H264");
		assertThat(first.width()).isEqualTo(640);
		assertThat(first.height()).isEqualTo(360);
		assertThat(await("cam-good", status -> status.inboundBytes() > first.inboundBytes()).receiving()).isTrue();
	}

	@Test
	void reportsTheErrorOfABrokenCameraAndNeverCallsItReceiving() throws InterruptedException {
		server.add(NODE, "cam-bad", "rtsp://localhost:8554/missing");

		assertThat(await("cam-bad", status -> status.receiving() || status.error() != null).receiving()).isFalse();
	}

	@Test
	void addsReplacesListsAndRemovesStreams() {
		server.add(NODE, "cam-list", "rtsp://localhost:8554/missing");
		server.add(NODE, "cam-list", "rtsp://localhost:8554/missing");
		assertThat(server.configuredPaths(NODE)).contains("cam-list");

		server.remove(NODE, "cam-list");
		server.remove(NODE, "cam-list");
		assertThat(server.configuredPaths(NODE)).doesNotContain("cam-list");
		assertThat(server.status(NODE, "cam-list")).isEmpty();
	}

	private MediaServer.Status await(String path, Predicate<MediaServer.Status> condition) throws InterruptedException {
		for (int attempt = 0; attempt < 150; attempt++) {
			MediaServer.Status status = server.status(NODE, path).orElseThrow();
			if (condition.test(status)) {
				return status;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("Nothing happened on " + path);
	}

}
