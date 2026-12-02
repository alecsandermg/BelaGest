package com.belagest.BelaGest.usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.belagest.BelaGest.config.PasswordConfig;
import com.belagest.BelaGest.config.SecurityConfig;

@WebMvcTest(UsuarioController.class)
@Import({ PasswordConfig.class, SecurityConfig.class })
class UsuarioControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private UsuarioService usuarioService;

	// Exigido pelo SecurityConfig (resource server); não é usado em rotas públicas
	@MockitoBean
	private JwtDecoder jwtDecoder;

	private static String json(String senha) {
		return """
				{"nome":"Maria","email":"maria@exemplo.com","senha":"%s",
				"telefone":"11999990000","nomeNegocio":"Studio Maria"}
				""".formatted(senha);
	}

	// Sem usuário autenticado e sem token CSRF, como um cadastro público
	private ResultActions cadastrar(String senha) throws Exception {
		return mockMvc.perform(post("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.content(json(senha)));
	}

	private void simularCadastroComSucesso() {
		Usuario usuario = new Usuario();
		usuario.setId(1L);
		usuario.setNome("Maria");
		usuario.setEmail("maria@exemplo.com");
		usuario.setSenhaHash("$2a$10$hashQueNaoPodeVazarNaResposta");
		usuario.setTelefone("11999990000");
		usuario.setNomeNegocio("Studio Maria");
		usuario.setDataCriacao(LocalDateTime.of(2026, 1, 15, 10, 30));

		when(usuarioService.cadastrarUsuario(anyString(), anyString(), anyString(), any(), any()))
				.thenReturn(usuario);
	}

	@Test
	void cadastroValidoRetorna201SemAutenticacaoNemCsrf() throws Exception {
		simularCadastroComSucesso();

		cadastrar("SenhaSegura123")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(1))
				.andExpect(jsonPath("$.nome").value("Maria"))
				.andExpect(jsonPath("$.email").value("maria@exemplo.com"))
				.andExpect(jsonPath("$.telefone").value("11999990000"))
				.andExpect(jsonPath("$.nomeNegocio").value("Studio Maria"))
				.andExpect(jsonPath("$.dataCriacao").exists());

		verify(usuarioService).cadastrarUsuario(
				eq("Maria"), eq("maria@exemplo.com"), eq("SenhaSegura123"),
				eq("11999990000"), eq("Studio Maria"));
	}

	@Test
	void respostaNaoContemSenhaNemSenhaHash() throws Exception {
		simularCadastroComSucesso();

		cadastrar("SenhaSegura123")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.senha").doesNotExist())
				.andExpect(jsonPath("$.senhaHash").doesNotExist())
				.andExpect(content().string(not(containsString("senha"))))
				.andExpect(content().string(not(containsString("SenhaSegura123"))))
				.andExpect(content().string(not(containsString("$2a$"))));
	}

	@Test
	void senhaComMenosDe8CaracteresRetorna400() throws Exception {
		cadastrar("1234567")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[?(@.field == 'senha')]").exists())
				.andExpect(content().string(not(containsString("1234567"))));

		verifyNoInteractions(usuarioService);
	}

	@Test
	void senhaComMaisDe72BytesUtf8Retorna400() throws Exception {
		// 40 x "ç" = 40 caracteres, porém 80 bytes
		cadastrar("ç".repeat(40))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[?(@.field == 'senha')]").exists());

		verifyNoInteractions(usuarioService);
	}

	@Test
	void senhaAsciiComMaisDe72BytesRetorna400() throws Exception {
		cadastrar("a".repeat(73))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[?(@.field == 'senha')]").exists());

		verifyNoInteractions(usuarioService);
	}

	@Test
	void senhaComExatamente72BytesRetorna201() throws Exception {
		simularCadastroComSucesso();
		String senha = "ç".repeat(36);
		assertThat(senha.getBytes(StandardCharsets.UTF_8)).hasSize(72);

		cadastrar(senha).andExpect(status().isCreated());

		verify(usuarioService).cadastrarUsuario(
				eq("Maria"), eq("maria@exemplo.com"), eq(senha), any(), any());
	}

}
