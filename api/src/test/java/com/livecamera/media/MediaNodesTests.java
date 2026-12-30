package com.livecamera.media;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import com.livecamera.TestProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MediaNodesTests {

	private final MediaNodes two = new MediaNodes(TestProperties.withNodes("media-1", "media-2"));

	private final MediaNodes three = new MediaNodes(TestProperties.withNodes("media-1", "media-2", "media-3"));

	@Test
	void addingAServerMovesOnlyCamerasThatGoToIt() {
		Map<String, Integer> load = new HashMap<>();
		Stream.generate(UUID::randomUUID).limit(3000).forEach(camera -> {
			String chosen = three.choose(camera, 0);
			load.merge(chosen, 1, Integer::sum);
			if (!chosen.equals("media-3")) {
				assertThat(chosen).isEqualTo(two.choose(camera, 0));
			}
		});
		assertThat(load.values()).hasSize(3).allSatisfy(count -> assertThat(count).isBetween(850, 1150));
	}

	@Test
	void everyFailedAttemptTriesTheNextServer() {
		UUID camera = UUID.randomUUID();
		assertThat(Stream.of(0, 1, 2).map(attempt -> three.choose(camera, attempt))).doesNotHaveDuplicates();
		assertThat(three.choose(camera, 3)).isEqualTo(three.choose(camera, 0));
	}

}
