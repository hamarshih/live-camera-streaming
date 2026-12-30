package com.livecamera.supervisor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.livecamera.AppProperties;
import com.livecamera.camera.Camera;
import com.livecamera.camera.CameraRepository;
import com.livecamera.camera.StreamStatus;
import com.livecamera.media.MediaNodes;
import com.livecamera.media.MediaServer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Runs on every instance of the API. The database hands each due camera to one instance at a
 * time, so there is no leader to elect and any instance can stop without notice.
 */
@Component
class SupervisorJobs {

	private static final Logger log = LoggerFactory.getLogger(SupervisorJobs.class);

	/** Longer than the slowest step: three calls to a media server that times out. */
	private static final Duration LEASE = Duration.ofSeconds(20);

	private static final Duration CONNECTING_INTERVAL = Duration.ofSeconds(1);

	private static final Duration LIVE_INTERVAL = Duration.ofSeconds(2);

	private final CameraRepository cameras;

	private final StreamSupervisor supervisor;

	private final MediaServer mediaServer;

	private final MediaNodes nodes;

	private final int batchSize;

	private final Clock clock;

	private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

	private final ConcurrentHashMap<String, Set<String>> suspects = new ConcurrentHashMap<>();

	SupervisorJobs(CameraRepository cameras, StreamSupervisor supervisor, MediaServer mediaServer, MediaNodes nodes,
			AppProperties properties, Clock clock, MeterRegistry metrics) {
		this.cameras = cameras;
		this.supervisor = supervisor;
		this.mediaServer = mediaServer;
		this.nodes = nodes;
		this.batchSize = properties.supervisor().batchSize();
		this.clock = clock;
		for (StreamStatus status : StreamStatus.values()) {
			Gauge.builder("livecamera.cameras", () -> cameras.countByStatus().getOrDefault(status, 0L))
				.description("Cameras by connection status")
				.tag("status", status.name().toLowerCase())
				.register(metrics);
		}
	}

	@Scheduled(fixedDelayString = "${app.supervisor.tick:500ms}")
	void superviseDueCameras() {
		List<Camera> due = cameras.claimDue(clock.instant(), LEASE, batchSize);
		due.forEach(camera -> workers.submit(() -> supervise(camera)));
	}

	private void supervise(Camera camera) {
		try {
			Camera updated = supervisor.advance(camera);
			if (updated.state().status() != camera.state().status()) {
				log.info("Camera {} is {}", camera.id(), updated.state().status());
			}
			if (!cameras.saveState(updated, nextCheck(updated))) {
				log.debug("Camera {} changed during the check", camera.id());
			}
		}
		catch (RuntimeException ex) {
			log.error("Check of camera {} failed", camera.id(), ex);
		}
	}

	private Instant nextCheck(Camera camera) {
		return switch (camera.state().status()) {
			case STOPPED -> null;
			case CONNECTING -> clock.instant().plus(CONNECTING_INTERVAL);
			case LIVE -> clock.instant().plus(LIVE_INTERVAL);
			case RECONNECTING -> camera.state().nextRetryAt();
		};
	}

	/**
	 * Removes streams that no camera claims, for example after a media server was unreachable
	 * during a stop. A stream must be unclaimed twice in a row, because a new one appears on
	 * the media server shortly before it is saved.
	 */
	@Scheduled(fixedDelayString = "${app.supervisor.cleanup:30s}", initialDelayString = "${app.supervisor.cleanup:30s}")
	void removeOrphanedStreams() {
		for (String node : nodes.all()) {
			try {
				Set<String> orphans = new HashSet<>(mediaServer.configuredPaths(node));
				orphans.removeIf(path -> !Camera.isMediaPath(path));
				orphans.removeAll(cameras.expectedPaths(node));
				Set<String> previous = suspects.put(node, orphans);
				for (String path : orphans) {
					if (previous != null && previous.contains(path)) {
						log.info("Removing orphaned stream {} from {}", path, node);
						mediaServer.remove(node, path);
					}
				}
			}
			catch (RestClientException ex) {
				log.warn("Media server {} is not reachable: {}", node, ex.getMessage());
			}
		}
	}

	@PreDestroy
	void stop() {
		workers.close();
	}

}
