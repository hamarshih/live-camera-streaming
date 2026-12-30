package com.livecamera.camera;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.livecamera.camera.StreamState.VideoSample;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CameraRepository {

	private final JdbcClient jdbc;

	public CameraRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Camera> findAll() {
		return jdbc.sql("SELECT * FROM camera ORDER BY created_at, id").query(CameraRepository::map).list();
	}

	public Optional<Camera> find(UUID id) {
		return jdbc.sql("SELECT * FROM camera WHERE id = :id").param("id", id).query(CameraRepository::map).optional();
	}

	/** Returns false when the camera limit is reached. */
	public boolean insert(Camera camera, int maxCameras, Instant nextCheckAt) {
		// Serialises concurrent inserts so that they cannot exceed the limit together.
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('camera-limit'))").query((rs, row) -> 1).single();
		return jdbc.sql("""
				INSERT INTO camera (id, name, source_encrypted, source_display, protocol, running, created_at,
				                    status, since, next_check_at)
				SELECT :id, :name, :encrypted, :display, :protocol, :running, :createdAt, :status, :since, :nextCheckAt
				WHERE (SELECT count(*) FROM camera) < :max
				""")
			.param("id", camera.id())
			.param("name", camera.name())
			.param("encrypted", camera.encryptedSource())
			.param("display", camera.displaySource())
			.param("protocol", camera.protocol())
			.param("running", camera.running())
			.param("createdAt", timestamp(camera.createdAt()))
			.param("status", camera.state().status().name())
			.param("since", timestamp(camera.state().since()))
			.param("nextCheckAt", timestamp(nextCheckAt), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("max", maxCameras)
			.update() == 1;
	}

	/** Records what the user wants. The supervisor then makes it happen. */
	public boolean setRunning(UUID id, boolean running, Instant now) {
		return jdbc
			.sql("UPDATE camera SET running = :running, next_check_at = :now, version = version + 1 WHERE id = :id")
			.param("running", running)
			.param("now", timestamp(now))
			.param("id", id)
			.update() == 1;
	}

	public void delete(UUID id) {
		jdbc.sql("DELETE FROM camera WHERE id = :id").param("id", id).update();
	}

	/**
	 * Takes the cameras that are due for a check and hides them from other instances for the
	 * length of the lease. If this instance dies, the lease ends and another one takes over.
	 */
	public List<Camera> claimDue(Instant now, Duration lease, int limit) {
		return jdbc.sql("""
				UPDATE camera SET next_check_at = :leaseEnd, version = version + 1
				WHERE id IN (SELECT id FROM camera WHERE next_check_at <= :now
				             ORDER BY next_check_at LIMIT :limit FOR UPDATE SKIP LOCKED)
				RETURNING *
				""")
			.param("leaseEnd", timestamp(now.plus(lease)))
			.param("now", timestamp(now))
			.param("limit", limit)
			.query(CameraRepository::map)
			.list();
	}

	/** Returns false when the camera was changed or deleted after it was read. */
	public boolean saveState(Camera camera, Instant nextCheckAt) {
		StreamState state = camera.state();
		VideoSample video = state.video();
		return jdbc.sql("""
				UPDATE camera SET status = :status, detail = :detail, node = :node, attempt = :attempt,
				    reconnects = :reconnects, since = :since, next_retry_at = :nextRetryAt,
				    inbound_bytes = :inboundBytes, sampled_at = :sampledAt, progress_at = :progressAt,
				    bitrate_kbps = :bitrate, viewers = :viewers, codec = :codec, width = :width, height = :height,
				    next_check_at = :nextCheckAt, version = version + 1
				WHERE id = :id AND version = :version
				""")
			.param("status", state.status().name())
			.param("detail", state.detail(), Types.VARCHAR)
			.param("node", state.node(), Types.VARCHAR)
			.param("attempt", state.attempt())
			.param("reconnects", state.reconnects())
			.param("since", timestamp(state.since()))
			.param("nextRetryAt", timestamp(state.nextRetryAt()), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("inboundBytes", video == null ? null : video.inboundBytes(), Types.BIGINT)
			.param("sampledAt", video == null ? null : timestamp(video.sampledAt()), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("progressAt", video == null ? null : timestamp(video.progressAt()), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("bitrate", video == null ? null : video.bitrateKbps(), Types.INTEGER)
			.param("viewers", video == null ? null : video.viewers(), Types.INTEGER)
			.param("codec", video == null ? null : video.codec(), Types.VARCHAR)
			.param("width", video == null ? null : video.width(), Types.INTEGER)
			.param("height", video == null ? null : video.height(), Types.INTEGER)
			.param("nextCheckAt", timestamp(nextCheckAt), Types.TIMESTAMP_WITH_TIMEZONE)
			.param("id", camera.id())
			.param("version", camera.version())
			.update() == 1;
	}

	/** Media paths that should exist on a node right now. */
	public Set<String> expectedPaths(String node) {
		return jdbc.sql("SELECT * FROM camera WHERE node = :node")
			.param("node", node)
			.query(CameraRepository::map)
			.list()
			.stream()
			.map(Camera::mediaPath)
			.collect(Collectors.toSet());
	}

	public Map<StreamStatus, Long> countByStatus() {
		Map<StreamStatus, Long> counts = new EnumMap<>(StreamStatus.class);
		jdbc.sql("SELECT status, count(*) AS total FROM camera GROUP BY status")
			.query((rs, row) -> counts.put(StreamStatus.valueOf(rs.getString("status")), rs.getLong("total")))
			.list();
		return counts;
	}

	private static Camera map(ResultSet rs, int row) throws SQLException {
		VideoSample video = rs.getTimestamp("sampled_at") == null ? null
				: new VideoSample(rs.getLong("inbound_bytes"), instant(rs, "sampled_at"), instant(rs, "progress_at"),
						rs.getInt("bitrate_kbps"), rs.getInt("viewers"), rs.getString("codec"),
						rs.getObject("width", Integer.class), rs.getObject("height", Integer.class));
		StreamState state = new StreamState(StreamStatus.valueOf(rs.getString("status")), rs.getString("detail"),
				rs.getString("node"), rs.getInt("attempt"), rs.getInt("reconnects"), instant(rs, "since"),
				instant(rs, "next_retry_at"), video);
		return new Camera(rs.getObject("id", UUID.class), rs.getString("name"), rs.getBytes("source_encrypted"),
				rs.getString("source_display"), rs.getString("protocol"), rs.getBoolean("running"),
				rs.getLong("version"), instant(rs, "created_at"), state);
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static OffsetDateTime timestamp(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

}
