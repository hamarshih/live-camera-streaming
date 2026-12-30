package com.livecamera.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.livecamera.AppProperties;

import org.springframework.stereotype.Component;

/** Derives one independent 256-bit key per purpose from the master secret. */
@Component
public class Keys {

	private final byte[] secret;

	public Keys(AppProperties properties) {
		this.secret = properties.secret().getBytes(StandardCharsets.UTF_8);
	}

	public SecretKey derive(String purpose, String algorithm) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret, "HmacSHA256"));
			byte[] key = mac.doFinal(("live-camera:" + purpose).getBytes(StandardCharsets.UTF_8));
			return new SecretKeySpec(key, algorithm);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
