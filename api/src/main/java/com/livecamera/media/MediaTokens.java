package com.livecamera.media;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import javax.crypto.SecretKey;

import com.livecamera.AppProperties;
import com.livecamera.security.Keys;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** Short-lived tokens that allow exactly one action on the media servers. */
@Component
public class MediaTokens {

	private static final String AUDIENCE = "media";

	private static final Duration CONTROL_TTL = Duration.ofMinutes(1);

	private final NimbusJwtEncoder encoder;

	private final NimbusJwtDecoder decoder;

	private final Duration viewerTtl;

	private final Clock clock;

	public MediaTokens(Keys keys, AppProperties properties, Clock clock) {
		SecretKey key = keys.derive("media-token", "HmacSHA256");
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		this.viewerTtl = properties.media().viewerTokenTtl();
		this.clock = clock;
	}

	public record Issued(String value, Instant expiresAt) {
	}

	public Issued forViewer(String username, String path) {
		return issue(username, "read", path, viewerTtl);
	}

	String forControlApi() {
		return issue("control-api", "api", "", CONTROL_TTL).value();
	}

	/** Returns when the permission ends, or empty if the token does not allow the action. */
	Optional<Instant> verify(String token, String action, String path) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		try {
			Jwt jwt = decoder.decode(token);
			boolean allowed = jwt.getAudience() != null && jwt.getAudience().contains(AUDIENCE)
					&& jwt.getClaimAsString("action").equals(action) && jwt.getClaimAsString("path").equals(path);
			return allowed ? Optional.of(jwt.getExpiresAt()) : Optional.empty();
		}
		catch (JwtException ex) {
			return Optional.empty();
		}
	}

	private Issued issue(String subject, String action, String path, Duration ttl) {
		Instant now = clock.instant();
		Instant expiresAt = now.plus(ttl);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(subject)
			.audience(List.of(AUDIENCE))
			.issuedAt(now)
			.expiresAt(expiresAt)
			.claim("action", action)
			.claim("path", path)
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return new Issued(encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(), expiresAt);
	}

}
