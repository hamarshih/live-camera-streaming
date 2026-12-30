package com.livecamera.source;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import com.livecamera.security.Keys;

import org.springframework.stereotype.Component;

/**
 * Encrypts camera URLs at rest because they often contain a camera password. The camera id
 * is authenticated with the data, so a stored value cannot be moved to another camera.
 */
@Component
public class SourceCipher {

	private static final int NONCE_LENGTH = 12;

	private static final int TAG_BITS = 128;

	private final SecretKey key;

	private final SecureRandom random = new SecureRandom();

	public SourceCipher(Keys keys) {
		this.key = keys.derive("source-encryption", "AES");
	}

	public byte[] encrypt(UUID cameraId, String url) {
		byte[] nonce = new byte[NONCE_LENGTH];
		random.nextBytes(nonce);
		byte[] encrypted = run(Cipher.ENCRYPT_MODE, cameraId, nonce, url.getBytes(StandardCharsets.UTF_8));
		return ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
	}

	public String decrypt(UUID cameraId, byte[] stored) {
		ByteBuffer buffer = ByteBuffer.wrap(stored);
		byte[] nonce = new byte[NONCE_LENGTH];
		buffer.get(nonce);
		byte[] encrypted = new byte[buffer.remaining()];
		buffer.get(encrypted);
		return new String(run(Cipher.DECRYPT_MODE, cameraId, nonce, encrypted), StandardCharsets.UTF_8);
	}

	private byte[] run(int mode, UUID cameraId, byte[] nonce, byte[] input) {
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(cameraId.toString().getBytes(StandardCharsets.US_ASCII));
			return cipher.doFinal(input);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("The camera URL could not be read. Has APP_SECRET changed?", ex);
		}
	}

}
