package com.livecamera;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import com.livecamera.media.MediaServer;

import org.springframework.web.client.ResourceAccessException;

/** Media servers in memory. Tests decide what each stream does and which servers are down. */
public class FakeMediaServer implements MediaServer {

	public final Map<String, String> streams = new TreeMap<>();

	public final Set<String> unreachable = new HashSet<>();

	private Status status = waiting();

	public void answer(Status next) {
		this.status = next;
	}

	public void reset() {
		streams.clear();
		unreachable.clear();
		status = waiting();
	}

	public static Status waiting() {
		return new Status(false, 0, 0, null, null, null, null);
	}

	public static Status receiving(long bytes) {
		return new Status(true, bytes, 1, "H264", 1280, 720, null);
	}

	public static Status failed(String error) {
		return new Status(false, 0, 0, null, null, null, error);
	}

	@Override
	public void add(String node, String path, String sourceUrl) {
		requireReachable(node);
		streams.put(node + "/" + path, sourceUrl);
	}

	@Override
	public void remove(String node, String path) {
		requireReachable(node);
		streams.remove(node + "/" + path);
	}

	@Override
	public Optional<Status> status(String node, String path) {
		requireReachable(node);
		return streams.containsKey(node + "/" + path) ? Optional.of(status) : Optional.empty();
	}

	@Override
	public Set<String> configuredPaths(String node) {
		requireReachable(node);
		Set<String> paths = new HashSet<>();
		streams.keySet().stream().filter(key -> key.startsWith(node + "/")).forEach(key -> paths.add(key.substring(node.length() + 1)));
		return paths;
	}

	private void requireReachable(String node) {
		if (unreachable.contains(node)) {
			throw new ResourceAccessException("connection refused");
		}
	}

}
