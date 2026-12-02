package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import com.belagest.BelaGest.config.JwtConfig;
import com.belagest.BelaGest.config.JwtProperties;

class JwtServiceTest {

	private static final JwtProperties PROPERTIES = new JwtProperties(
			"segredo-ficticio-do-servico-jwt-com-mais-de-32-bytes", "belagest", Duration.ofMinutes(30));

	private final JwtConfig config = new JwtConfig();
	private final JwtDecoder decoder = config.jwtDecoder(PROPERTIES);

	@Test
	void emiteTokenHs256ComClaimsEsperadas() {
		Instant agora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		JwtService service = new JwtService(
				config.jwtEncoder(PROPERTIES), PROPERTIES, Clock.fixed(agora, ZoneOffset.UTC));

		TokenEmitido emitido = service.emitirAccessToken(42L);
		Jwt jwt = decoder.decode(emitido.token());

		assertThat(jwt.getHeaders().get("alg")).isEqualTo("HS256");
		assertThat(jwt.getSubject()).isEqualTo("42");
		assertThat(jwt.getClaimAsString("iss")).isEqualTo("belagest");
		assertThat(jwt.getIssuedAt()).isEqualTo(agora);
		assertThat(jwt.getExpiresAt()).isEqualTo(agora.plus(Duration.ofMinutes(30)));
		assertThat(emitido.expiraEm()).isEqualTo(agora.plus(Duration.ofMinutes(30)));
		assertThat(emitido.expiraEmSegundos()).isEqualTo(1800);
	}

	@Test
	void tokenContemSomenteAsClaimsMinimas() {
		JwtService service = new JwtService(config.jwtEncoder(PROPERTIES), PROPERTIES, Clock.systemUTC());

		Jwt jwt = decoder.decode(service.emitirAccessToken(7L).token());

		assertThat(jwt.getClaims().keySet()).containsExactlyInAnyOrder("iss", "sub", "iat", "exp");
	}

	@Test
	void toStringDoTokenEmitidoNaoExpoeOToken() {
		JwtService service = new JwtService(config.jwtEncoder(PROPERTIES), PROPERTIES, Clock.systemUTC());
		TokenEmitido emitido = service.emitirAccessToken(7L);

		assertThat(emitido.toString()).doesNotContain(emitido.token());
	}

}
