package com.belagest.BelaGest.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import javax.crypto.spec.SecretKeySpec;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Fábrica de tokens (válidos e adulterados) para os testes de segurança. */
public final class JwtTestTokens {

	private JwtTestTokens() {
	}

	public static String criar(String secret, MacAlgorithm algoritmo, String issuer,
			String subject, Instant emitidoEm, Instant expiraEm) {

		NimbusJwtEncoder encoder = NimbusJwtEncoder
				.withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
				.algorithm(algoritmo)
				.build();

		JwtClaimsSet.Builder claims = JwtClaimsSet.builder();
		if (issuer != null) {
			claims.issuer(issuer);
		}
		if (subject != null) {
			claims.subject(subject);
		}
		if (emitidoEm != null) {
			claims.issuedAt(emitidoEm);
		}
		if (expiraEm != null) {
			claims.expiresAt(expiraEm);
		}

		return encoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(algoritmo).build(), claims.build())).getTokenValue();
	}

	public static String valido(String secret, String issuer, String subject) {
		Instant agora = Instant.now();
		return criar(secret, MacAlgorithm.HS256, issuer, subject, agora, agora.plusSeconds(600));
	}

	/** Token sem assinatura (alg=none), que nunca deve ser aceito. */
	public static String semAssinatura(String issuer, String subject) {
		Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
		Instant agora = Instant.now();
		String header = base64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
		String payload = base64.encodeToString((
				"{\"iss\":\"" + issuer + "\",\"sub\":\"" + subject + "\",\"iat\":" + agora.getEpochSecond()
				+ ",\"exp\":" + agora.plusSeconds(600).getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8));
		return header + "." + payload + ".";
	}

}
