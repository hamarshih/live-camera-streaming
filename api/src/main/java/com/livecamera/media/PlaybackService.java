package com.livecamera.media;

import com.livecamera.camera.Camera;
import com.livecamera.camera.StreamStatus;

import org.springframework.stereotype.Service;

@Service
public class PlaybackService {

	private final MediaTokens tokens;

	public PlaybackService(MediaTokens tokens) {
		this.tokens = tokens;
	}

	public Playback open(Camera camera, String username) {
		if (!camera.running() || camera.state().status() != StreamStatus.LIVE) {
			throw new NotLiveException();
		}
		String path = camera.mediaPath();
		String base = "/media/" + camera.state().node();
		MediaTokens.Issued token = tokens.forViewer(username, path);
		return new Playback(base + "/webrtc/" + path + "/whep", base + "/hls/" + path + "/index.m3u8", token.value(),
				token.expiresAt());
	}

	public static class NotLiveException extends RuntimeException {

		NotLiveException() {
			super("This camera is not live right now.");
		}

	}

}
