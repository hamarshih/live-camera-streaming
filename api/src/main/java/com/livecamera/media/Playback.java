package com.livecamera.media;

import java.time.Instant;

/** Everything a browser needs to watch one camera. */
public record Playback(String whepUrl, String hlsUrl, String token, Instant expiresAt) {
}
