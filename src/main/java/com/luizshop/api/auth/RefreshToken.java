package com.luizshop.api.auth;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Valor do cookie: id da sessão (16 bytes) seguido de um segredo aleatório (32 bytes), em Base64 para URL.
 */
record RefreshToken(UUID sessionId, byte[] secret) {

	private static final int ID_BYTES = 16;

	private static final int SECRET_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	static byte[] newSecret() {
		var secret = new byte[SECRET_BYTES];
		RANDOM.nextBytes(secret);
		return secret;
	}

	static Optional<RefreshToken> parse(String value) {
		if (value == null) {
			return Optional.empty();
		}
		byte[] bytes;
		try {
			bytes = Base64.getUrlDecoder().decode(value);
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
		if (bytes.length != ID_BYTES + SECRET_BYTES) {
			return Optional.empty();
		}
		var buffer = ByteBuffer.wrap(bytes);
		var id = new UUID(buffer.getLong(), buffer.getLong());
		var secret = new byte[SECRET_BYTES];
		buffer.get(secret);
		return Optional.of(new RefreshToken(id, secret));
	}

	String value() {
		var bytes = ByteBuffer.allocate(ID_BYTES + SECRET_BYTES)
			.putLong(sessionId.getMostSignificantBits())
			.putLong(sessionId.getLeastSignificantBits())
			.put(secret)
			.array();
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static byte[] hash(byte[] secret) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(secret);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Override
	public String toString() {
		return "RefreshToken[sessionId=" + sessionId + "]";
	}

}
