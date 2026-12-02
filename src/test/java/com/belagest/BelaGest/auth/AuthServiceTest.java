package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.ProviderNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

	@Mock
	private AuthenticationManager authenticationManager;

	@Mock
	private JwtService jwtService;

	private AuthService service() {
		return new AuthService(authenticationManager, jwtService);
	}

	@Test
	void loginValidoEmiteTokenParaOIdDaUsuaria() {
		UsuarioAutenticado principal = new UsuarioAutenticado(42L, "maria@exemplo.com", "hash");
		Authentication autenticada = UsernamePasswordAuthenticationToken.authenticated(
				principal, null, principal.getAuthorities());
		TokenEmitido emitido = new TokenEmitido("token", Instant.now(), 1800);
		when(authenticationManager.authenticate(any())).thenReturn(autenticada);
		when(jwtService.emitirAccessToken(42L)).thenReturn(emitido);

		assertThat(service().login("maria@exemplo.com", "SenhaSegura123")).isSameAs(emitido);
	}

	@Test
	void normalizaOEmailAntesDeAutenticar() {
		UsuarioAutenticado principal = new UsuarioAutenticado(1L, "maria@exemplo.com", "hash");
		when(authenticationManager.authenticate(any())).thenReturn(
				UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
		when(jwtService.emitirAccessToken(1L)).thenReturn(new TokenEmitido("t", Instant.now(), 1800));

		service().login("  Maria@Exemplo.COM ", "SenhaSegura123");

		ArgumentCaptor<Authentication> captor = ArgumentCaptor.forClass(Authentication.class);
		verify(authenticationManager).authenticate(captor.capture());
		assertThat(captor.getValue().getName()).isEqualTo("maria@exemplo.com");
		assertThat(captor.getValue().getCredentials()).isEqualTo("SenhaSegura123");
	}

	@Test
	void credenciaisInvalidasNaoEmitemTokenENaoRevelamOMotivo() {
		when(authenticationManager.authenticate(any()))
				.thenThrow(new BadCredentialsException("senha incorreta para maria@exemplo.com"));

		assertThatThrownBy(() -> service().login("maria@exemplo.com", "errada"))
				.isInstanceOf(CredenciaisInvalidasException.class)
				.hasMessage("E-mail ou senha inválidos.")
				.hasNoCause();

		verify(jwtService, never()).emitirAccessToken(any());
	}

	@Test
	void usuarioInexistenteEContaComStatusInvalidoTambemRetornamCredenciaisInvalidas() {
		when(authenticationManager.authenticate(any()))
				.thenThrow(new UsernameNotFoundException("Usuária não encontrada"))
				.thenThrow(new DisabledException("conta desabilitada"));

		assertThatThrownBy(() -> service().login("maria@exemplo.com", "x"))
				.isInstanceOf(CredenciaisInvalidasException.class);
		assertThatThrownBy(() -> service().login("maria@exemplo.com", "x"))
				.isInstanceOf(CredenciaisInvalidasException.class);
		verifyNoInteractions(jwtService);
	}

	@Test
	void falhaInternaNaoViraCredenciaisInvalidasNemAuthenticationException() {
		InternalAuthenticationServiceException falha = new InternalAuthenticationServiceException(
				"banco indisponível", new IllegalStateException("conexão recusada"));
		when(authenticationManager.authenticate(any())).thenThrow(falha);

		assertThatThrownBy(() -> service().login("maria@exemplo.com", "SenhaSegura123"))
				.isInstanceOf(FalhaAutenticacaoException.class)
				.isNotInstanceOf(AuthenticationException.class)
				.isNotInstanceOf(CredenciaisInvalidasException.class)
				.hasNoCause()
				.hasMessage("Falha interna ao autenticar.")
				.hasMessageNotContaining("maria@exemplo.com")
				.hasMessageNotContaining("SenhaSegura123");
		verifyNoInteractions(jwtService);
	}

	@Test
	void outrasFalhasDeAutenticacaoDoFrameworkTambemSaoInternas() {
		when(authenticationManager.authenticate(any()))
				.thenThrow(new AuthenticationServiceException("falha"))
				.thenThrow(new ProviderNotFoundException("sem provider"));

		assertThatThrownBy(() -> service().login("maria@exemplo.com", "x"))
				.isInstanceOf(FalhaAutenticacaoException.class);
		assertThatThrownBy(() -> service().login("maria@exemplo.com", "x"))
				.isInstanceOf(FalhaAutenticacaoException.class);
		verifyNoInteractions(jwtService);
	}

	@Test
	void excecoesNaoRelacionadasAAutenticacaoSaoPropagadasSemConversao() {
		RuntimeException erro = new IllegalStateException("erro inesperado");
		when(authenticationManager.authenticate(any())).thenThrow(erro);

		assertThatThrownBy(() -> service().login("maria@exemplo.com", "x")).isSameAs(erro);
	}

}
