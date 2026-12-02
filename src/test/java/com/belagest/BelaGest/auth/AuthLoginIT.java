package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.belagest.BelaGest.support.PostgresTestConfig;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class AuthLoginIT {

	private static final String SENHA = "SenhaSegura123";
	private static final String EMAIL = "maria@exemplo.com";

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtDecoder jwtDecoder;

	@Autowired
	private JsonMapper jsonMapper;

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private record Resposta(int status, String corpo, List<String> setCookie, String cacheControl) {

		JsonNode json() {
			return MAPPER.readTree(corpo);
		}
	}

	@BeforeEach
	void prepararUsuaria() {
		jdbc.update("DELETE FROM usuario");
		EntityExchangeResult<String> cadastro = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("""
						{"nome":"Maria","email":"%s","senha":"%s"}
						""".formatted(EMAIL, SENHA))
				.exchange()
				.returnResult(String.class);
		assertThat(cadastro.getStatus().value()).isEqualTo(201);
	}

	private Resposta login(String corpoJson) {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body(corpoJson)
				.exchange()
				.returnResult(String.class);

		return new Resposta(
				result.getStatus().value(),
				result.getResponseBody(),
				result.getResponseHeaders().getOrEmpty("Set-Cookie"),
				result.getResponseHeaders().getCacheControl());
	}

	private Resposta login(String email, String senha) {
		return login("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, senha));
	}

	@Test
	void credenciaisCorretasRetornamTokenValidoDaUsuaria() {
		Resposta resposta = login(EMAIL, SENHA);

		assertThat(resposta.status()).isEqualTo(200);
		JsonNode json = resposta.json();
		assertThat(json.get("tokenType").asString()).isEqualTo("Bearer");
		assertThat(json.get("expiresIn").asLong()).isEqualTo(1800);

		Long id = jdbc.queryForObject("SELECT id FROM usuario WHERE email = ?", Long.class, EMAIL);
		Jwt jwt = jwtDecoder.decode(json.get("accessToken").asString());
		assertThat(jwt.getSubject()).isEqualTo(String.valueOf(id));
		assertThat(jwt.getClaimAsString("iss")).isEqualTo("belagest");
		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(30));
		assertThat(jwt.getClaims().keySet()).containsExactlyInAnyOrder("iss", "sub", "iat", "exp");
	}

	@Test
	void respostaDeLoginNaoContemInformacoesSensiveisENaoCriaSessao() {
		Resposta resposta = login(EMAIL, SENHA);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().propertyNames()).containsExactlyInAnyOrder("accessToken", "tokenType", "expiresIn");
		String hash = jdbc.queryForObject("SELECT senha_hash FROM usuario", String.class);
		assertThat(resposta.corpo())
				.doesNotContain(SENHA)
				.doesNotContain(hash)
				.doesNotContain("senha")
				.doesNotContain(EMAIL);
		assertThat(resposta.cacheControl()).contains("no-store");
		assertThat(resposta.setCookie()).isEmpty();
	}

	@Test
	void emailComLetrasMaiusculasAutentica() {
		assertThat(login("MARIA@Exemplo.COM", SENHA).status()).isEqualTo(200);
		assertThat(login("  Maria@Exemplo.com ", SENHA).status()).isEqualTo(200);
	}

	@Test
	void senhaIncorretaRetorna401() {
		Resposta resposta = login(EMAIL, "SenhaErrada123");

		assertThat(resposta.status()).isEqualTo(401);
		assertThat(resposta.corpo()).doesNotContain("accessToken");
	}

	@Test
	void emailInexistenteRetorna401IgualASenhaIncorreta() {
		Resposta senhaErrada = login(EMAIL, "SenhaErrada123");
		Resposta emailInexistente = login("ninguem@exemplo.com", SENHA);

		assertThat(emailInexistente.status()).isEqualTo(401).isEqualTo(senhaErrada.status());
		for (String campo : List.of("status", "error", "message", "path")) {
			assertThat(emailInexistente.json().get(campo)).isEqualTo(senhaErrada.json().get(campo));
		}
		assertThat(emailInexistente.json().get("message").asString()).isEqualTo("E-mail ou senha inválidos.");
		assertThat(emailInexistente.corpo())
				.doesNotContain("ninguem@exemplo.com")
				.doesNotContain("não encontrad")
				.doesNotContain("Exception");
	}

	@Test
	void senhaComMaisDe72BytesRetorna400SemProcessarAutenticacao() {
		Resposta resposta = login(EMAIL, "ç".repeat(37));

		assertThat(resposta.status()).isEqualTo(400);
		assertThat(resposta.corpo()).doesNotContain("accessToken").doesNotContain("ç".repeat(37));
	}

	@Test
	void camposObrigatoriosEJsonMalformadoRetornam400() {
		assertThat(login("{\"email\":\"\",\"senha\":\"\"}").status()).isEqualTo(400);
		assertThat(login("{}").status()).isEqualTo(400);
		assertThat(login("{\"email\":").status()).isEqualTo(400);
	}

	@Test
	void loginEPublicoSemTokenNemCsrf() {
		// Nenhum header de autenticação ou CSRF é enviado em login()
		assertThat(login(EMAIL, SENHA).status()).isNotIn(401, 403);
	}

}
