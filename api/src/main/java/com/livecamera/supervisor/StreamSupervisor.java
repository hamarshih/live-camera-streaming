package com.livecamera.supervisor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.livecamera.AppProperties;
import com.livecamera.camera.Camera;
import com.livecamera.camera.StreamState;
import com.livecamera.camera.StreamState.VideoSample;
import com.livecamera.camera.StreamStatus;
import com.livecamera.media.MediaNodes;
import com.livecamera.media.MediaServer;
import com.livecamera.source.InvalidSourceException;
import com.livecamera.source.SourceCipher;
import com.livecamera.source.SourceUrlPolicy;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Moves one camera one step closer to what the user asked for. It never waits for a camera:
 * each step looks at the media server, decides, and returns the new state.
 */
@Component
public class StreamSupervisor {

	private static final Logger log = LoggerFactory.getLogger(StreamSupervisor.class);

	private final MediaServer mediaServer;

	private final MediaNodes nodes;

	private final SourceUrlPolicy policy;

	private final SourceCipher cipher;

	private final AppProperties.Supervisor settings;

	private final Backoff backoff;

	private final Clock clock;

	private final Counter reconnects;

	public StreamSupervisor(MediaServer mediaServer, MediaNodes nodes, SourceUrlPolicy policy, SourceCipher cipher,
			AppProperties properties, Clock clock, MeterRegistry metrics) {
		this.mediaServer = mediaServer;
		this.nodes = nodes;
		this.policy = policy;
		this.cipher = cipher;
		this.settings = properties.supervisor();
		this.backoff = new Backoff(settings.initialBackoff(), settings.maxBackoff());
		this.clock = clock;
		this.reconnects = Counter.builder("livecamera.stream.failures")
			.description("Connections that failed or were lost")
			.register(metrics);
	}

	public Camera advance(Camera camera) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		StreamState state = camera.state();
		if (!camera.running()) {
			release(camera);
			return state.status() == StreamStatus.STOPPED ? camera : camera.withState(StreamState.stopped(now));
		}
		return camera.withState(switch (state.status()) {
			case STOPPED -> connect(camera, now);
			case RECONNECTING -> now.isBefore(state.nextRetryAt()) ? state : connect(camera, now);
			case CONNECTING, LIVE -> observe(camera, now);
		});
	}

	private StreamState connect(Camera camera, Instant now) {
		StreamState state = camera.state();
		String node = nodes.choose(camera.id(), state.attempt());
		try {
			String url = cipher.decrypt(camera.id(), camera.encryptedSource());
			policy.check(url);
			mediaServer.add(node, camera.mediaPath(), url);
			return state.connecting(node, now);
		}
		catch (InvalidSourceException ex) {
			return fail(camera, ex.getMessage(), now);
		}
		catch (HttpClientErrorException.BadRequest ex) {
			return fail(camera, "The media server does not accept this URL.", now);
		}
		catch (RestClientException ex) {
			return fail(camera, "The media server is not reachable.", now);
		}
	}

	private StreamState observe(Camera camera, Instant now) {
		StreamState state = camera.state();
		Optional<MediaServer.Status> found;
		try {
			found = mediaServer.status(state.node(), camera.mediaPath());
		}
		catch (RestClientException ex) {
			return fail(camera, "The media server is not reachable.", now);
		}
		if (found.isEmpty()) {
			return fail(camera, "The media server was restarted.", now);
		}
		MediaServer.Status status = found.get();
		if (status.receiving()) {
			return state.status() == StreamStatus.LIVE ? sample(camera, status, now)
					: state.live(measure(status, null, now), now);
		}
		if (status.error() != null) {
			return fail(camera, ConnectionErrors.describe(status.error()), now);
		}
		if (state.status() == StreamStatus.LIVE) {
			return fail(camera, "The camera closed the connection.", now);
		}
		if (elapsed(state.since(), now, settings.connectTimeout())) {
			return fail(camera, "The camera did not answer in time.", now);
		}
		return state;
	}

	private StreamState sample(Camera camera, MediaServer.Status status, Instant now) {
		StreamState state = camera.state();
		VideoSample sample = measure(status, state.video(), now);
		if (elapsed(sample.progressAt(), now, settings.stallTimeout())) {
			return fail(camera, "The camera stopped sending video.", now);
		}
		return state.sampled(sample, elapsed(state.since(), now, settings.stableAfter()));
	}

	private static VideoSample measure(MediaServer.Status status, VideoSample previous, Instant now) {
		long bytes = status.inboundBytes();
		Instant progressAt = previous == null || bytes != previous.inboundBytes() ? now : previous.progressAt();
		return new VideoSample(bytes, now, progressAt, bitrate(bytes, previous, now), status.viewers(), status.codec(),
				status.width(), status.height());
	}

	/** Smoothed, because HLS sources deliver video in bursts of several seconds. */
	private static int bitrate(long bytes, VideoSample previous, Instant now) {
		if (previous == null || bytes < previous.inboundBytes()) {
			return 0;
		}
		long millis = Math.max(1, Duration.between(previous.sampledAt(), now).toMillis());
		double current = (bytes - previous.inboundBytes()) * 8.0 / millis;
		return (int) Math.round(previous.bitrateKbps() == 0 ? current : 0.8 * previous.bitrateKbps() + 0.2 * current);
	}

	private StreamState fail(Camera camera, String reason, Instant now) {
		release(camera);
		reconnects.increment();
		Duration delay = backoff.delay(camera.state().attempt() + 1);
		log.warn("Camera {} failed: {} Next attempt in {} ms.", camera.id(), reason, delay.toMillis());
		return camera.state().reconnecting(reason, delay, now);
	}

	private void release(Camera camera) {
		String node = camera.state().node();
		if (node == null) {
			return;
		}
		try {
			mediaServer.remove(node, camera.mediaPath());
		}
		catch (RestClientException ex) {
			log.warn("Stream of camera {} is left on {} for the cleanup job.", camera.id(), node);
		}
	}

	private static boolean elapsed(Instant since, Instant now, Duration limit) {
		return Duration.between(since, now).compareTo(limit) >= 0;
	}

}
