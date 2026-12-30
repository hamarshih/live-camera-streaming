package com.livecamera.media;

import java.util.Optional;
import java.util.Set;

/** Control operations on the media servers. Failures to reach one are RestClientExceptions. */
public interface MediaServer {

	/** Makes a node pull the source. Replaces an existing path of the same name. */
	void add(String node, String path, String sourceUrl);

	/** Removes the path and disconnects its viewers. Does nothing if it is already gone. */
	void remove(String node, String path);

	Optional<Status> status(String node, String path);

	Set<String> configuredPaths(String node);

	/**
	 * @param receiving video is arriving from the camera
	 * @param error last connection error, or null
	 */
	record Status(boolean receiving, long inboundBytes, int viewers, String codec, Integer width, Integer height,
			String error) {
	}

}
