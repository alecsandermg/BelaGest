package com.belagest.BelaGest.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.UsuarioRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uma falha interna ao autenticar (ex.: banco indisponível) deve resultar em 500
 * genérico, nunca em 401, e sem expor detalhes técnicos nem dados da requisição.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class AuthLoginFalhaInternaIT {

	private static final String EMAIL = "maria@exemplo.com";
	private static final String SENHA = "SenhaSegura123";

	@Autowired
	private RestTestClient client;

	@MockitoBean
	private UsuarioRepository usuarioRepository;

	@Test
	void falhaDeBancoDuranteOLoginRetorna500GenericoENao401(CapturedOutput saida) {
		when(usuarioRepository.findByEmail(anyString())).thenThrow(
				new DataAccessResourceFailureException("Connection to db-interno:5432 refused (" + EMAIL + ")"));

		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(EMAIL, SENHA))
				.exchange()
				.returnResult(String.class);

		assertThat(result.getStatus().value()).isEqualTo(500);
		String corpo = result.getResponseBody();
		JsonNode json = JsonMapper.builder().build().readTree(corpo);
		assertThat(json.get("status").asInt()).isEqualTo(500);
		assertThat(json.get("error").asString()).isEqualTo("Internal Server Error");
		assertThat(json.get("message").asString()).isEqualTo("Erro interno do servidor.");
		assertThat(json.get("path").asString()).isEqualTo("/api/auth/login");
		assertThat(corpo)
				.doesNotContain("accessToken")
				.doesNotContain(EMAIL)
				.doesNotContain(SENHA)
				.doesNotContain("db-interno")
				.doesNotContain("Exception")
				.doesNotContain("E-mail ou senha");

		// O log registra a falha (classe da causa), mas nunca e-mail, senha ou a mensagem da causa
		assertThat(saida.getAll())
				.contains("Falha interna ao autenticar")
				.contains("DataAccessResourceFailureException")
				.doesNotContain(EMAIL)
				.doesNotContain(SENHA)
				.doesNotContain("db-interno");
	}

}
