package com.livecamera.camera;

import java.time.Instant;
import java.util.UUID;

/**
 * @param encryptedSource the stream URL, readable only through SourceCipher
 * @param displaySource the stream URL without credentials
 * @param running whether a user wants this camera to stream
 * @param version changes on every write; protects a user action from a late supervisor write
 */
public record Camera(UUID id, String name, byte[] encryptedSource, String displaySource, String protocol,
		boolean running, long version, Instant createdAt, StreamState state) {

	private static final String PATH_PREFIX = "cam-";

	/** Name of this camera's stream on the media server. */
	public String mediaPath() {
		return PATH_PREFIX + id;
	}

	public static boolean isMediaPath(String path) {
		return path.startsWith(PATH_PREFIX);
	}

	public Camera withState(StreamState newState) {
		return new Camera(id, name, encryptedSource, displaySource, protocol, running, version, createdAt, newState);
	}

}
