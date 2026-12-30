package com.livecamera.media;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.livecamera.AppProperties;

import org.springframework.stereotype.Component;

/**
 * Spreads cameras over the media servers with rendezvous hashing: adding a server moves only
 * the cameras that now belong to it.
 */
@Component
public class MediaNodes {

	private final List<String> nodes;

	public MediaNodes(AppProperties properties) {
		this.nodes = List.copyOf(properties.media().nodes());
	}

	public List<String> all() {
		return nodes;
	}

	/** Each failed attempt moves on to the camera's next choice, so a dead server is left behind. */
	public String choose(UUID cameraId, int attempt) {
		List<String> ranked = nodes.stream()
			.sorted(Comparator.comparingLong((String node) -> score(cameraId, node)).reversed())
			.toList();
		return ranked.get(attempt % ranked.size());
	}

	private static long score(UUID cameraId, String node) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
				.digest((cameraId + "/" + node).getBytes(StandardCharsets.UTF_8));
			return ByteBuffer.wrap(hash).getLong();
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
