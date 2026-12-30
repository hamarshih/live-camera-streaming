package com.livecamera.camera;

import java.time.Duration;
import java.time.Instant;

/**
 * What the supervisor last observed for one camera.
 *
 * @param detail reason for the last failure, or null
 * @param node media server that holds the stream, or null
 * @param attempt failed connections in a row
 * @param reconnects failures since the camera was started
 * @param since when the current status began
 * @param nextRetryAt when a RECONNECTING camera is tried again
 * @param video last measurement, only while LIVE
 */
public record StreamState(StreamStatus status, String detail, String node, int attempt, int reconnects, Instant since,
		Instant nextRetryAt, VideoSample video) {

	/**
	 * @param progressAt when the byte counter last moved
	 */
	public record VideoSample(long inboundBytes, Instant sampledAt, Instant progressAt, int bitrateKbps, int viewers,
			String codec, Integer width, Integer height) {
	}

	public static StreamState stopped(Instant now) {
		return new StreamState(StreamStatus.STOPPED, null, null, 0, 0, now, null, null);
	}

	public StreamState connecting(String node, Instant now) {
		return new StreamState(StreamStatus.CONNECTING, detail, node, attempt, reconnects, now, null, null);
	}

	public StreamState live(VideoSample sample, Instant now) {
		return new StreamState(StreamStatus.LIVE, null, node, attempt, reconnects, now, null, sample);
	}

	public StreamState sampled(VideoSample sample, boolean stable) {
		return new StreamState(status, null, node, stable ? 0 : attempt, reconnects, since, null, sample);
	}

	public StreamState reconnecting(String reason, Duration delay, Instant now) {
		return new StreamState(StreamStatus.RECONNECTING, reason, null, attempt + 1, reconnects + 1, now,
				now.plus(delay), null);
	}

}
