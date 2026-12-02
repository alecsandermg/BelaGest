package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class UsuarioAtualTest {

	private final UsuarioAtual usuarioAtual = new UsuarioAtual();

	@AfterEach
	void limparContexto() {
		SecurityContextHolder.clearContext();
	}

	private static Jwt jwt(String subject) {
		return Jwt.withTokenValue("token-ficticio")
				.header("alg", "HS256")
				.subject(subject)
				.issuedAt(Instant.now())
				.expiresAt(Instant.now().plusSeconds(60))
				.build();
	}

	@Test
	void retornaOIdDoSubjectDoTokenValidado() {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt("42"), List.of()));

		assertThat(usuarioAtual.id()).isEqualTo(42L);
	}

	@Test
	void semAutenticacaoLancaExcecao() {
		assertThatThrownBy(usuarioAtual::id).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
	}

	@Test
	void autenticacaoQueNaoVeioDeJwtNaoEAceita() {
		SecurityContextHolder.getContext().setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated("42", null, List.of()));

		assertThatThrownBy(usuarioAtual::id).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
	}

	@Test
	void subjectNaoNumericoNaoEAceito() {
		SecurityContextHolder.getContext().setAuthentication(
				new JwtAuthenticationToken(jwt("maria@exemplo.com"), List.of()));

		assertThatThrownBy(usuarioAtual::id).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
	}

}
