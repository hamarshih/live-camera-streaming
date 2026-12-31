package com.livecamera.camera;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.livecamera.camera.StreamState.VideoSample;
import com.livecamera.media.Playback;
import com.livecamera.media.PlaybackService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cameras")
class CameraController {

	private final CameraService cameras;

	private final PlaybackService playback;

	CameraController(CameraService cameras, PlaybackService playback) {
		this.cameras = cameras;
		this.playback = playback;
	}

	@GetMapping
	List<CameraView> list() {
		return cameras.list().stream().map(CameraView::of).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	CameraView add(@Valid @RequestBody NewCamera request) {
		return CameraView.of(cameras.add(request.name(), request.url(), Boolean.TRUE.equals(request.allowDuplicate())));
	}

	@PostMapping("/{id}/start")
	CameraView start(@PathVariable UUID id) {
		return CameraView.of(cameras.setRunning(id, true));
	}

	@PostMapping("/{id}/stop")
	CameraView stop(@PathVariable UUID id) {
		return CameraView.of(cameras.setRunning(id, false));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		cameras.delete(id);
	}

	@PostMapping("/{id}/playback")
	Playback play(@PathVariable UUID id, Authentication user) {
		return playback.open(cameras.get(id), user.getName());
	}

	/** @param allowDuplicate optional, for a stream that was already added */
	record NewCamera(
			@NotBlank(message = "Enter a name.") @Size(max = 80, message = "The name is too long.") String name,
			@NotBlank(message = "Enter the stream URL.") String url, Boolean allowDuplicate) {

		@Override
		public String toString() {
			return "NewCamera[name=" + name + "]";
		}

	}

	record CameraView(UUID id, String name, String source, String protocol, boolean running, StreamStatus status,
			String detail, int attempt, int reconnects, Instant since, Instant nextRetryAt, Video video) {

		record Video(int bitrateKbps, int viewers, String codec, Integer width, Integer height) {
		}

		static CameraView of(Camera camera) {
			StreamState state = camera.state();
			VideoSample video = state.video();
			return new CameraView(camera.id(), camera.name(), camera.displaySource(), camera.protocol(),
					camera.running(), state.status(), state.detail(), state.attempt(), state.reconnects(),
					state.since(), state.nextRetryAt(), video == null ? null : new Video(video.bitrateKbps(),
							video.viewers(), video.codec(), video.width(), video.height()));
		}

	}

}
