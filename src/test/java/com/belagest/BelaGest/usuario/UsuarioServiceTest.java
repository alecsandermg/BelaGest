package com.belagest.BelaGest.usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UsuarioServiceTest {

	private static final String SENHA = "SenhaSegura123";

	@Mock
	private UsuarioRepository usuarioRepository;

	@Mock
	private PasswordEncoder passwordEncoder;

	private UsuarioService service(PasswordEncoder encoder) {
		return new UsuarioService(usuarioRepository, encoder);
	}

	@Test
	void cadastraUsuarioComDadosValidos() {
		when(usuarioRepository.existsByEmail("maria@exemplo.com")).thenReturn(false);
		when(passwordEncoder.encode(SENHA)).thenReturn("hash-codificado");
		when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

		Usuario resultado = service(passwordEncoder).cadastrarUsuario(
				"Maria", "maria@exemplo.com", SENHA, "11999990000", "Studio Maria");

		ArgumentCaptor<Usuario> captor = ArgumentCaptor.forClass(Usuario.class);
		verify(usuarioRepository).save(captor.capture());
		Usuario salvo = captor.getValue();

		assertThat(resultado).isSameAs(salvo);
		assertThat(salvo.getNome()).isEqualTo("Maria");
		assertThat(salvo.getEmail()).isEqualTo("maria@exemplo.com");
		assertThat(salvo.getSenhaHash()).isEqualTo("hash-codificado");
		assertThat(salvo.getTelefone()).isEqualTo("11999990000");
		assertThat(salvo.getNomeNegocio()).isEqualTo("Studio Maria");
	}

	@Test
	void normalizaEmailAntesDeConsultarESalvar() {
		when(usuarioRepository.existsByEmail("maria@exemplo.com")).thenReturn(false);
		when(passwordEncoder.encode(SENHA)).thenReturn("hash");
		when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

		Usuario resultado = service(passwordEncoder).cadastrarUsuario(
				"Maria", "  Maria@Exemplo.COM  ", SENHA, null, null);

		verify(usuarioRepository).existsByEmail("maria@exemplo.com");
		assertThat(resultado.getEmail()).isEqualTo("maria@exemplo.com");
	}

	@Test
	void armazenaSenhaComBCryptNuncaEmTextoPuro() {
		when(usuarioRepository.existsByEmail(anyString())).thenReturn(false);
		when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));
		BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

		Usuario resultado = service(bcrypt).cadastrarUsuario(
				"Maria", "maria@exemplo.com", SENHA, null, null);

		assertThat(resultado.getSenhaHash())
				.isNotEqualTo(SENHA)
				.doesNotContain(SENHA)
				.matches("^\\$2[aby]\\$\\d{2}\\$.{53}$");
		assertThat(bcrypt.matches(SENHA, resultado.getSenhaHash())).isTrue();
	}

	@Test
	void lancaExcecaoQuandoEmailJaExiste() {
		when(usuarioRepository.existsByEmail("maria@exemplo.com")).thenReturn(true);

		assertThatThrownBy(() -> service(passwordEncoder).cadastrarUsuario(
				"Maria", "Maria@Exemplo.com", SENHA, null, null))
				.isInstanceOf(EmailJaCadastradoException.class);
	}

	@Test
	void naoSalvaNemCodificaSenhaQuandoEmailJaExiste() {
		when(usuarioRepository.existsByEmail("maria@exemplo.com")).thenReturn(true);

		assertThatThrownBy(() -> service(passwordEncoder).cadastrarUsuario(
				"Maria", "maria@exemplo.com", SENHA, null, null))
				.isInstanceOf(EmailJaCadastradoException.class);

		verify(usuarioRepository, never()).save(any());
		verifyNoInteractions(passwordEncoder);
		verify(usuarioRepository).existsByEmail("maria@exemplo.com");
		verifyNoMoreInteractions(usuarioRepository);
	}

}
