package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.config.JwtProperties;
import com.belagest.BelaGest.support.JwtTestTokens;
import com.belagest.BelaGest.support.PostgresTestConfig;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Testa o servidor real: filter chain, resource server JWT, handlers 401/403
 * e a abstração UsuarioAtual, usando uma rota protegida registrada só nos testes.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class JwtSegurancaIT {

	private static final String SENHA = "SenhaSegura123";
	private static final String OUTRO_SEGREDO = "outro-segredo-ficticio-com-mais-de-32-bytes-ok";

	@TestConfiguration(proxyBeanMethods = false)
	@EnableMethodSecurity
	static class RotasDeTeste {

		@Bean
		RotaProtegida rotaProtegida(UsuarioAtual usuarioAtual) {
			return new RotaProtegida(usuarioAtual);
		}
	}

	// Não é escaneado: classes aninhadas em testes ficam fora do component scan
	@RestController
	@RequestMapping("/api/teste")
	static class RotaProtegida {

		private final UsuarioAtual usuarioAtual;

		RotaProtegida(UsuarioAtual usuarioAtual) {
			this.usuarioAtual = usuarioAtual;
		}

		@GetMapping("/me")
		String me() {
			return String.valueOf(usuarioAtual.id());
		}

		@GetMapping("/admin")
		@PreAuthorize("hasAuthority('SCOPE_admin')")
		String admin() {
			return "admin";
		}
	}

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private record Resposta(int status, String corpo, List<String> wwwAuthenticate, List<String> setCookie) {

		JsonNode json() {
			return MAPPER.readTree(corpo);
		}
	}

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtProperties jwtProperties;

	@Autowired
	private JsonMapper jsonMapper;

	@BeforeEach
	void limpar() {
		jdbc.update("DELETE FROM usuario");
	}

	private Resposta enviar(HttpMethod metodo, String uri, String authorization) {
		RestTestClient.RequestBodySpec spec = client.method(metodo).uri(uri);
		if (authorization != null) {
			spec = spec.header("Authorization", authorization);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);

		return new Resposta(
				result.getStatus().value(),
				result.getResponseBody(),
				result.getResponseHeaders().getOrEmpty("WWW-Authenticate"),
				result.getResponseHeaders().getOrEmpty("Set-Cookie"));
	}

	private Resposta get(String uri, String token) {
		return enviar(HttpMethod.GET, uri, token == null ? null : "Bearer " + token);
	}

	private void cadastrar(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":\"Maria\",\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange()
				.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(201);
	}

	private String loginToken(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange()
				.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return jsonMapper.readTree(result.getResponseBody()).get("accessToken").asString();
	}

	private Long idDe(String email) {
		return jdbc.queryForObject("SELECT id FROM usuario WHERE email = ?", Long.class, email);
	}

	private void verificarNaoAutenticado(Resposta resposta, String path) {
		assertThat(resposta.status()).isEqualTo(401);
		assertThat(resposta.wwwAuthenticate()).containsExactly("Bearer");
		assertThat(resposta.setCookie()).isEmpty();
		JsonNode json = resposta.json();
		assertThat(json.get("status").asInt()).isEqualTo(401);
		assertThat(json.get("error").asString()).isEqualTo("Unauthorized");
		assertThat(json.get("message").asString()).isEqualTo("Autenticação necessária ou token inválido.");
		assertThat(json.get("path").asString()).isEqualTo(path);
		assertThat(json.has("timestamp")).isTrue();
		// O motivo da rejeição não pode ser exposto ao cliente
		assertThat(resposta.corpo()).doesNotContain("expired", "signature", "issuer", "Jwt", "Exception");
	}

	@Test
	void rotaProtegidaSemTokenRetorna401EmFormatoApiErrorResponse() {
		verificarNaoAutenticado(get("/api/teste/me", null), "/api/teste/me");
	}

	@Test
	void rotaInexistenteSemTokenTambemRetorna401() {
		assertThat(get("/api/nao-existe", null).status()).isEqualTo(401);
	}

	@Test
	void tokenValidoAutorizaEIdentificaAUsuariaPeloToken() {
		cadastrar("maria@exemplo.com");
		cadastrar("joana@exemplo.com");

		Resposta maria = get("/api/teste/me", loginToken("maria@exemplo.com"));
		Resposta joana = get("/api/teste/me", loginToken("joana@exemplo.com"));

		assertThat(maria.status()).isEqualTo(200);
		assertThat(maria.corpo()).isEqualTo(String.valueOf(idDe("maria@exemplo.com")));
		assertThat(joana.status()).isEqualTo(200);
		assertThat(joana.corpo()).isEqualTo(String.valueOf(idDe("joana@exemplo.com")));
		assertThat(maria.corpo()).isNotEqualTo(joana.corpo());
		assertThat(maria.setCookie()).isEmpty();
	}

	@Test
	void tokenValidoEmRotaInexistenteRetorna404NaoAutenticacao() {
		cadastrar("maria@exemplo.com");

		assertThat(get("/api/nao-existe", loginToken("maria@exemplo.com")).status()).isEqualTo(404);
	}

	@Test
	void tokenValidoSemPermissaoRetorna403EmFormatoApiErrorResponse() {
		cadastrar("maria@exemplo.com");

		Resposta resposta = get("/api/teste/admin", loginToken("maria@exemplo.com"));

		assertThat(resposta.status()).isEqualTo(403);
		JsonNode json = resposta.json();
		assertThat(json.get("status").asInt()).isEqualTo(403);
		assertThat(json.get("error").asString()).isEqualTo("Forbidden");
		assertThat(json.get("message").asString()).isEqualTo("Acesso negado.");
		assertThat(json.get("path").asString()).isEqualTo("/api/teste/admin");
	}

	@Test
	void tokenExpiradoRetorna401() {
		Instant agora = Instant.now();
		String expirado = JwtTestTokens.criar(segredo(), MacAlgorithm.HS256, jwtProperties.issuer(), "1",
				agora.minusSeconds(7200), agora.minusSeconds(3600));

		verificarNaoAutenticado(get("/api/teste/me", expirado), "/api/teste/me");
	}

	@Test
	void tokenMalformadoRetorna401() {
		verificarNaoAutenticado(get("/api/teste/me", "isto-nao-e-um-jwt"), "/api/teste/me");
		verificarNaoAutenticado(get("/api/teste/me", "abc.def.ghi"), "/api/teste/me");
	}

	@Test
	void tokenComAssinaturaInvalidaRetorna401() {
		String token = JwtTestTokens.valido(OUTRO_SEGREDO, jwtProperties.issuer(), "1");

		verificarNaoAutenticado(get("/api/teste/me", token), "/api/teste/me");
	}

	@Test
	void tokenComIssuerInvalidoRetorna401() {
		String token = JwtTestTokens.valido(segredo(), "outra-aplicacao", "1");

		verificarNaoAutenticado(get("/api/teste/me", token), "/api/teste/me");
	}

	@Test
	void tokenSemAssinaturaAlgNoneRetorna401() {
		String token = JwtTestTokens.semAssinatura(jwtProperties.issuer(), "1");

		verificarNaoAutenticado(get("/api/teste/me", token), "/api/teste/me");
	}

	@Test
	void tokenComSubjectNaoNumericoRetorna401() {
		String token = JwtTestTokens.valido(segredo(), jwtProperties.issuer(), "maria@exemplo.com");

		verificarNaoAutenticado(get("/api/teste/me", token), "/api/teste/me");
	}

	@Test
	void esquemasDeAutenticacaoDiferentesDeBearerRetornam401() {
		verificarNaoAutenticado(enviar(HttpMethod.GET, "/api/teste/me", "Basic bWFyaWE6c2VuaGE="), "/api/teste/me");
	}

	@Test
	void rotasPublicasContinuamPublicas() {
		// Cadastro e login funcionam sem token (cadastrar/loginToken não enviam Authorization)
		cadastrar("maria@exemplo.com");
		assertThat(loginToken("maria@exemplo.com")).isNotBlank();
		assertThat(get("/error", null).status()).isNotIn(401, 403);
	}

	@Test
	void errosDeValidacaoEConflitoNaoViramAutenticacao() {
		cadastrar("maria@exemplo.com");

		EntityExchangeResult<String> duplicado = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":\"Maria\",\"email\":\"maria@exemplo.com\",\"senha\":\"%s\"}".formatted(SENHA))
				.exchange()
				.returnResult(String.class);
		EntityExchangeResult<String> invalido = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{}")
				.exchange()
				.returnResult(String.class);

		assertThat(duplicado.getStatus().value()).isEqualTo(409);
		assertThat(invalido.getStatus().value()).isEqualTo(400);
	}

	private String segredo() {
		return jwtProperties.secret();
	}

}
