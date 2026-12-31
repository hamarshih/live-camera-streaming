package com.livecamera;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import com.jayway.jsonpath.JsonPath;
import com.livecamera.camera.Camera;
import com.livecamera.camera.CameraRepository;
import com.livecamera.camera.StreamState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ApiTests {

	private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

	private static final RequestPostProcessor VIEWER = user("viewer").roles("VIEWER");

	@Autowired
	private MockMvc http;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private CameraRepository cameras;

	@Autowired
	private FakeMediaServer media;

	@BeforeEach
	void clean() {
		jdbc.sql("DELETE FROM camera").update();
		media.reset();
	}

	private static MockHttpServletRequestBuilder newCamera(String name, String url) {
		return post("/api/cameras").with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\": \"%s\", \"url\": \"%s\"}".formatted(name, url));
	}

	private static MockHttpServletRequestBuilder newCamera(String name, String url, boolean allowDuplicate) {
		return newCamera(name, url)
			.content("{\"name\": \"%s\", \"url\": \"%s\", \"allowDuplicate\": %s}".formatted(name, url, allowDuplicate));
	}

	private String add() throws Exception {
		String body = http.perform(newCamera("Gate", "rtsp://bob:hunter2@8.8.8.8/live?key=abc").with(ADMIN))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private void makeLive() {
		Camera camera = cameras.claimDue(Instant.now().plusSeconds(60), Duration.ofSeconds(1), 1).getFirst();
		Instant now = Instant.now();
		StreamState live = camera.state()
			.connecting("media-1", now)
			.live(new StreamState.VideoSample(1, now, now, 0, 0, "H264", 640, 360), now);
		assertThat(cameras.saveState(camera.withState(live), null)).isTrue();
	}

	private static MockHttpServletRequestBuilder signIn(String address, String password) {
		return post("/api/login").with(csrf()).with(request -> {
			request.setRemoteAddr(address);
			return request;
		}).param("username", "admin").param("password", password);
	}

	@Test
	void visitorsSeeNothing() throws Exception {
		http.perform(get("/api/session")).andExpect(status().isOk()).andExpect(jsonPath("$.username").isEmpty());
		http.perform(get("/api/cameras")).andExpect(status().isUnauthorized());
		http.perform(newCamera("Gate", "rtsp://8.8.8.8/x")).andExpect(status().isUnauthorized());
	}

	@Test
	void fiveWrongPasswordsBlockAnAddressButNoOneElse() throws Exception {
		for (int attempt = 0; attempt < 5; attempt++) {
			http.perform(signIn("203.0.113.9", "wrong"))
				.andExpect(status().isUnauthorized());
		}
		http.perform(signIn("203.0.113.9", "admin-password"))
			.andExpect(status().isTooManyRequests());
		http.perform(signIn("203.0.113.10", "admin-password"))
			.andExpect(status().isNoContent());
	}

	@Test
	void viewersCanOnlyWatch() throws Exception {
		String id = add();
		makeLive();
		http.perform(get("/api/cameras").with(VIEWER)).andExpect(status().isOk());
		http.perform(post("/api/cameras/" + id + "/playback").with(csrf()).with(VIEWER)).andExpect(status().isOk());
		http.perform(newCamera("Gate", "rtsp://8.8.8.8/x").with(VIEWER)).andExpect(status().isForbidden());
		http.perform(post("/api/cameras/" + id + "/stop").with(csrf()).with(VIEWER)).andExpect(status().isForbidden());
		http.perform(delete("/api/cameras/" + id).with(csrf()).with(VIEWER)).andExpect(status().isForbidden());
	}

	@Test
	void cameraPasswordsNeverLeaveTheServer(CapturedOutput output) throws Exception {
		add();
		String list = http.perform(get("/api/cameras").with(ADMIN)).andReturn().getResponse().getContentAsString();
		byte[] stored = jdbc.sql("SELECT source_encrypted FROM camera").query(byte[].class).single();
		String row = jdbc.sql("SELECT row_to_json(camera)::text FROM camera").query(String.class).single();

		assertThat(list).contains("rtsp://8.8.8.8/live?...").doesNotContain("hunter2", "bob", "abc");
		assertThat(new String(stored, StandardCharsets.ISO_8859_1) + row).doesNotContain("hunter2");
		assertThat(output).contains("added: rtsp://8.8.8.8/live").doesNotContain("hunter2");
	}

	@Test
	void explainsRefusedCameras() throws Exception {
		http.perform(newCamera("Router", "http://192.168.1.1/").with(ADMIN))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.field").value("url"))
			.andExpect(jsonPath("$.detail").value(containsString("private network")));
		http.perform(newCamera(" ", "rtsp://8.8.8.8/x").with(ADMIN))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.field").value("name"));
	}

	@Test
	void startsStopsAndDeletes() throws Exception {
		String id = add();
		http.perform(post("/api/cameras/" + id + "/stop").with(csrf()).with(ADMIN))
			.andExpect(jsonPath("$.running").value(false));
		http.perform(post("/api/cameras/" + id + "/start").with(csrf()).with(ADMIN))
			.andExpect(jsonPath("$.running").value(true));
		http.perform(delete("/api/cameras/" + id).with(csrf()).with(ADMIN)).andExpect(status().isNoContent());
		http.perform(delete("/api/cameras/" + id).with(csrf()).with(ADMIN)).andExpect(status().isNotFound());
	}

	@Test
	void theSameCameraIsAddedTwiceOnlyOnPurpose() throws Exception {
		add();
		String again = "rtsp://eve:secret@8.8.8.8:554/live?key=abc";
		String refusal = http.perform(newCamera("Copy", again).with(ADMIN))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.duplicateOf").value("Gate"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(refusal).doesNotContain("hunter2", "bob", "abc");
		assertThat(cameras.findAll()).hasSize(1);

		http.perform(newCamera("Copy", again, true).with(ADMIN)).andExpect(status().isCreated());
		assertThat(cameras.findAll()).hasSize(2);
	}

	@Test
	void anUnreadableCameraDoesNotPreventAddingOthers() throws Exception {
		add();
		jdbc.sql("UPDATE camera SET source_encrypted = :value").param("value", new byte[40]).update();
		http.perform(newCamera("Door", "rtsp://8.8.8.8/door").with(ADMIN)).andExpect(status().isCreated());
	}

	@Test
	void theCameraLimitIsEnforced() throws Exception {
		for (int each = 0; each < 5; each++) {
			http.perform(newCamera("Gate", "rtsp://8.8.8.8/" + each).with(ADMIN)).andExpect(status().isCreated());
		}
		http.perform(newCamera("One more", "rtsp://8.8.8.8/x").with(ADMIN)).andExpect(status().isConflict());
	}

	@Test
	void aPlaybackTokenOpensOneCameraForWatchingOnly() throws Exception {
		String id = add();
		http.perform(post("/api/cameras/" + id + "/playback").with(csrf()).with(ADMIN)).andExpect(status().isConflict());
		makeLive();
		String body = http.perform(post("/api/cameras/" + id + "/playback").with(csrf()).with(ADMIN))
			.andExpect(jsonPath("$.whepUrl").value("/media/media-1/webrtc/cam-" + id + "/whep"))
			.andExpect(jsonPath("$.hlsUrl").value(startsWith("/media/media-1/hls/cam-" + id)))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String token = JsonPath.read(body, "$.token");

		authorize(token, "read", "cam-" + id, 200);
		authorize(token, "read", "cam-other", 401);
		authorize(token, "publish", "cam-" + id, 401);
		authorize(token, "api", "", 401);
		authorize("", "read", "cam-" + id, 401);
		authorize(token.substring(0, token.length() - 4) + "AAAA", "read", "cam-" + id, 401);
	}

	private void authorize(String token, String action, String path, int expected) throws Exception {
		http.perform(post("/internal/media/authorize").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\": \"%s\", \"action\": \"%s\", \"path\": \"%s\", \"protocol\": \"webrtc\"}".formatted(token,
					action, path)))
			.andExpect(status().is(expected));
	}

}
