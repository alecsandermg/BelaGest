package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@ExtendWith(MockitoExtension.class)
class UsuarioUserDetailsServiceTest {

	@Mock
	private UsuarioRepository usuarioRepository;

	@Test
	void carregaPorEmailNormalizado() {
		Usuario usuario = new Usuario();
		usuario.setId(42L);
		usuario.setEmail("maria@exemplo.com");
		usuario.setSenhaHash("$2a$10$hash");
		when(usuarioRepository.findByEmail("maria@exemplo.com")).thenReturn(Optional.of(usuario));

		UserDetails detalhes = new UsuarioUserDetailsService(usuarioRepository)
				.loadUserByUsername("  MARIA@Exemplo.com ");

		assertThat(detalhes).isInstanceOf(UsuarioAutenticado.class);
		assertThat(((UsuarioAutenticado) detalhes).id()).isEqualTo(42L);
		assertThat(detalhes.getUsername()).isEqualTo("maria@exemplo.com");
		assertThat(detalhes.getPassword()).isEqualTo("$2a$10$hash");
		assertThat(detalhes.getAuthorities()).isEmpty();
		assertThat(detalhes.toString()).doesNotContain("$2a$");
	}

	@Test
	void emailInexistenteLancaUsernameNotFound() {
		when(usuarioRepository.findByEmail("nao@existe.com")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> new UsuarioUserDetailsService(usuarioRepository)
				.loadUserByUsername("nao@existe.com"))
				.isInstanceOf(UsernameNotFoundException.class)
				.hasMessageNotContaining("nao@existe.com");
	}

}
