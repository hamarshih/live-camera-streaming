package com.livecamera.media;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by the media servers for every connection they receive. It is reachable only inside
 * the container network, and it reveals nothing without a valid token.
 */
@RestController
class MediaAuthController {

	private final MediaTokens tokens;

	MediaAuthController(MediaTokens tokens) {
		this.tokens = tokens;
	}

	@PostMapping("/internal/media/authorize")
	ResponseEntity<Map<String, Instant>> authorize(@RequestBody MediaRequest request) {
		String path = request.path() == null ? "" : request.path();
		return tokens.verify(request.token(), request.action(), path)
			.map(expiresAt -> ResponseEntity.ok(Map.of("expireAt", expiresAt)))
			.orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
	}

	record MediaRequest(String token, String action, String path) {

		@Override
		public String toString() {
			return "MediaRequest[action=" + action + ", path=" + path + "]";
		}

	}

}
