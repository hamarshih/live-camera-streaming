package com.livecamera.camera;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.livecamera.AppProperties;
import com.livecamera.media.MediaServer;
import com.livecamera.source.SourceCipher;
import com.livecamera.source.SourceUrlPolicy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CameraService {

	private static final Logger log = LoggerFactory.getLogger(CameraService.class);

	private final CameraRepository cameras;

	private final SourceUrlPolicy policy;

	private final SourceCipher cipher;

	private final MediaServer mediaServer;

	private final AppProperties properties;

	private final Clock clock;

	public CameraService(CameraRepository cameras, SourceUrlPolicy policy, SourceCipher cipher, MediaServer mediaServer,
			AppProperties properties, Clock clock) {
		this.cameras = cameras;
		this.policy = policy;
		this.cipher = cipher;
		this.mediaServer = mediaServer;
		this.properties = properties;
		this.clock = clock;
	}

	public List<Camera> list() {
		return cameras.findAll();
	}

	public Camera get(UUID id) {
		return cameras.find(id).orElseThrow(CameraNotFoundException::new);
	}

	@Transactional
	public Camera add(String name, String url) {
		URI source = policy.check(url);
		UUID id = UUID.randomUUID();
		Instant now = now();
		Camera camera = new Camera(id, name.strip(), cipher.encrypt(id, source.toASCIIString()),
				SourceUrlPolicy.display(source), SourceUrlPolicy.protocol(source), true, 0, now,
				StreamState.stopped(now));
		if (!cameras.insert(camera, properties.maxCameras(), now)) {
			throw new CameraLimitException(properties.maxCameras());
		}
		log.info("Camera {} added: {}", id, camera.displaySource());
		return camera;
	}

	public Camera setRunning(UUID id, boolean running) {
		if (!cameras.setRunning(id, running, now())) {
			throw new CameraNotFoundException();
		}
		log.info("Camera {} {}", id, running ? "started" : "stopped");
		return get(id);
	}

	public void delete(UUID id) {
		Camera camera = get(id);
		cameras.delete(id);
		log.info("Camera {} deleted", id);
		if (camera.state().node() != null) {
			try {
				mediaServer.remove(camera.state().node(), camera.mediaPath());
			}
			catch (RuntimeException ex) {
				log.warn("Stream of deleted camera {} is left for the cleanup job: {}", id, ex.getMessage());
			}
		}
	}

	/** PostgreSQL stores microseconds, so finer values would not survive a round trip. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	public static class CameraNotFoundException extends RuntimeException {

		CameraNotFoundException() {
			super("This camera no longer exists.");
		}

	}

	public static class CameraLimitException extends RuntimeException {

		CameraLimitException(int max) {
			super("The limit of " + max + " cameras is reached. Delete a camera first.");
		}

	}

}
