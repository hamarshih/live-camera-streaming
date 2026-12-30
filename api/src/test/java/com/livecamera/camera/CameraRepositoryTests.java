package com.livecamera.camera;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import com.livecamera.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class CameraRepositoryTests {

	private static final Duration LEASE = Duration.ofSeconds(20);

	@Autowired
	private CameraRepository cameras;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private PlatformTransactionManager transactions;

	private final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

	@BeforeEach
	void clean() {
		jdbc.sql("DELETE FROM camera").update();
	}

	private Camera newCamera() {
		return new Camera(UUID.randomUUID(), "Camera", new byte[] { 1 }, "rtsp://8.8.8.8/x", "RTSP", true, 0, now,
				StreamState.stopped(now));
	}

	private boolean insert(int limit) {
		return Boolean.TRUE
			.equals(new TransactionTemplate(transactions).execute(status -> cameras.insert(newCamera(), limit, now)));
	}

	@Test
	void aCameraIsHandedToOneInstanceUntilItsLeaseEnds() {
		insert(5);
		assertThat(cameras.claimDue(now, LEASE, 10)).hasSize(1);
		assertThat(cameras.claimDue(now, LEASE, 10)).isEmpty();
		assertThat(cameras.claimDue(now.plus(LEASE), LEASE, 10)).hasSize(1);
	}

	@Test
	void instancesNeverShareACamera() throws Exception {
		IntStream.range(0, 40).forEach(each -> insert(40));
		try (ExecutorService instances = Executors.newFixedThreadPool(4)) {
			List<Future<List<Camera>>> claims = IntStream.range(0, 8)
				.mapToObj(each -> instances.submit(() -> cameras.claimDue(now, LEASE, 10)))
				.toList();
			List<UUID> claimed = new ArrayList<>();
			for (Future<List<Camera>> claim : claims) {
				claim.get().forEach(camera -> claimed.add(camera.id()));
			}
			assertThat(claimed).doesNotHaveDuplicates();
		}
	}

	@Test
	void aLateSupervisorWriteCannotUndoAStop() {
		insert(5);
		Camera claimed = cameras.claimDue(now, LEASE, 1).getFirst();
		cameras.setRunning(claimed.id(), false, now);

		assertThat(cameras.saveState(claimed.withState(claimed.state().connecting("media-1", now)), now)).isFalse();
		assertThat(cameras.find(claimed.id()).orElseThrow().running()).isFalse();
	}

	@Test
	void storesTheWholeState() {
		insert(5);
		Camera claimed = cameras.claimDue(now, LEASE, 1).getFirst();
		StreamState live = claimed.state()
			.connecting("media-1", now)
			.live(new StreamState.VideoSample(5_000_000_000L, now, now, 1500, 3, "H264", 1920, 1080), now);

		assertThat(cameras.saveState(claimed.withState(live), now)).isTrue();
		assertThat(cameras.find(claimed.id()).orElseThrow().state()).isEqualTo(live);
		assertThat(cameras.expectedPaths("media-1")).containsExactly(claimed.mediaPath());
	}

	@Test
	void concurrentInsertsRespectTheLimit() throws Exception {
		try (ExecutorService users = Executors.newFixedThreadPool(8)) {
			List<Future<Boolean>> inserts = IntStream.range(0, 16).mapToObj(each -> users.submit(() -> insert(3))).toList();
			int accepted = 0;
			for (Future<Boolean> insert : inserts) {
				accepted += insert.get() ? 1 : 0;
			}
			assertThat(accepted).isEqualTo(3);
		}
	}

}
