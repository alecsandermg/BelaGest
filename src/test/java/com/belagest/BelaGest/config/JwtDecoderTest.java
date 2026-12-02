package com.belagest.BelaGest.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import com.belagest.BelaGest.support.JwtTestTokens;

/** Valida as regras do decoder: assinatura HS256, expiração, issuer e claims obrigatórias. */
class JwtDecoderTest {

	private static final String SEGREDO = "segredo-ficticio-do-decoder-com-mais-de-32-bytes";
	private static final String OUTRO_SEGREDO = "outro-segredo-ficticio-com-mais-de-32-bytes-ok";
	private static final String ISSUER = "belagest";

	private final JwtDecoder decoder = new JwtConfig()
			.jwtDecoder(new JwtProperties(SEGREDO, ISSUER, Duration.ofMinutes(30)));

	private static String token(String secret, MacAlgorithm alg, String issuer, String sub,
			Instant iat, Instant exp) {
		return JwtTestTokens.criar(secret, alg, issuer, sub, iat, exp);
	}

	@Test
	void aceitaTokenValido() {
		Jwt jwt = decoder.decode(JwtTestTokens.valido(SEGREDO, ISSUER, "42"));

		assertThat(jwt.getSubject()).isEqualTo("42");
		assertThat(jwt.getClaimAsString("iss")).isEqualTo(ISSUER);
	}

	@Test
	void rejeitaTokenExpirado() {
		Instant agora = Instant.now();
		String expirado = token(SEGREDO, MacAlgorithm.HS256, ISSUER, "42",
				agora.minusSeconds(7200), agora.minusSeconds(3600));

		assertThatThrownBy(() -> decoder.decode(expirado)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaTokenMalformado() {
		assertThatThrownBy(() -> decoder.decode("isto-nao-e-um-jwt")).isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode("abc.def.ghi")).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaAssinaturaInvalida() {
		String outraAssinatura = JwtTestTokens.valido(OUTRO_SEGREDO, ISSUER, "42");

		assertThatThrownBy(() -> decoder.decode(outraAssinatura)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaPayloadAdulteradoMantendoAssinatura() {
		String[] partes = JwtTestTokens.valido(SEGREDO, ISSUER, "42").split("\\.");
		String payloadDeOutroToken = JwtTestTokens.valido(SEGREDO, ISSUER, "43").split("\\.")[1];
		String adulterado = partes[0] + "." + payloadDeOutroToken + "." + partes[2];

		assertThatThrownBy(() -> decoder.decode(adulterado)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaIssuerInvalido() {
		String outroIssuer = JwtTestTokens.valido(SEGREDO, "outra-aplicacao", "42");

		assertThatThrownBy(() -> decoder.decode(outroIssuer)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaTokenSemIssuer() {
		String semIssuer = JwtTestTokens.valido(SEGREDO, null, "42");

		assertThatThrownBy(() -> decoder.decode(semIssuer)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaTokenSemExpiracao() {
		String semExp = token(SEGREDO, MacAlgorithm.HS256, ISSUER, "42", Instant.now(), null);

		assertThatThrownBy(() -> decoder.decode(semExp)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaSubjectAusenteOuNaoNumerico() {
		Instant agora = Instant.now();
		Instant exp = agora.plusSeconds(600);

		assertThatThrownBy(() -> decoder.decode(
				token(SEGREDO, MacAlgorithm.HS256, ISSUER, null, agora, exp))).isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode(
				token(SEGREDO, MacAlgorithm.HS256, ISSUER, "maria@exemplo.com", agora, exp)))
				.isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode(
				token(SEGREDO, MacAlgorithm.HS256, ISSUER, "-1", agora, exp))).isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaTokenSemAssinaturaAlgNone() {
		assertThatThrownBy(() -> decoder.decode(JwtTestTokens.semAssinatura(ISSUER, "42")))
				.isInstanceOf(JwtException.class);
	}

	@Test
	void rejeitaOutroAlgoritmoHmacMesmoComOMesmoSegredo() {
		Instant agora = Instant.now();
		String hs384 = token(SEGREDO, MacAlgorithm.HS384, ISSUER, "42", agora, agora.plusSeconds(600));

		assertThatThrownBy(() -> decoder.decode(hs384)).isInstanceOf(JwtException.class);
	}

}
