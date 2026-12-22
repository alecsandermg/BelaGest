package com.belagest.BelaGest.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.belagest.BelaGest.support.PostgresTestConfig;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class CorsIT {

	private static final String ORIGEM_ANGULAR = "http://localhost:4200";
	private static final String ORIGEM_NAO_APROVADA = "http://evil.example";

	@Autowired
	private RestTestClient client;

	@Autowired
	@Qualifier("corsConfigurationSource")
	private CorsConfigurationSource corsSource;

	private EntityExchangeResult<String> enviar(HttpMethod metodo, String uri, String origem, String... headers) {
		RestTestClient.RequestBodySpec spec = client.method(metodo).uri(uri).header(HttpHeaders.ORIGIN, origem);
		for (int i = 0; i < headers.length; i += 2) {
			spec = spec.header(headers[i], headers[i + 1]);
		}
		return spec.exchange().returnResult(String.class);
	}

	@Test
	void origemDoAngularRecebeCabecalhoCorsEmRotaPublica() {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.header(HttpHeaders.ORIGIN, ORIGEM_ANGULAR)
				.contentType(MediaType.APPLICATION_JSON)
				.body("{}")
				.exchange()
				.returnResult(String.class);

		// 400 de validação: a requisição chegou ao controller e a resposta liberou a origem
		assertThat(result.getStatus().value()).isEqualTo(400);
		HttpHeaders headers = result.getResponseHeaders();
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ORIGEM_ANGULAR);
		assertThat(headers.containsHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isFalse();
		assertThat(headers.containsHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS)).isFalse();
	}

	@Test
	void origemNaoAprovadaERejeitadaSemCabecalhosCors() {
		EntityExchangeResult<String> result = enviar(HttpMethod.GET, "/api/clientes", ORIGEM_NAO_APROVADA);

		assertThat(result.getStatus().value()).isEqualTo(403);
		assertThat(result.getResponseHeaders().containsHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isFalse();
	}

	@Test
	void preflightComAuthorizationDaOrigemAprovadaERespondidoSemAutenticacao() {
		EntityExchangeResult<String> result = enviar(HttpMethod.OPTIONS, "/api/clientes", ORIGEM_ANGULAR,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET",
				HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type");

		assertThat(result.getStatus().value()).isEqualTo(200);
		HttpHeaders headers = result.getResponseHeaders();
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ORIGEM_ANGULAR);
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS)).contains("GET");
		assertThat(headers.getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS).toLowerCase())
				.contains("authorization", "content-type");
		assertThat(headers.containsHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isFalse();
	}

	@Test
	void preflightDeOrigemNaoAprovadaEHeaderOuMetodoNaoPermitidosSaoRejeitados() {
		assertThat(enviar(HttpMethod.OPTIONS, "/api/clientes", ORIGEM_NAO_APROVADA,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET").getStatus().value()).isEqualTo(403);

		assertThat(enviar(HttpMethod.OPTIONS, "/api/clientes", ORIGEM_ANGULAR,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET",
				HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-custom").getStatus().value()).isEqualTo(403);

		assertThat(enviar(HttpMethod.OPTIONS, "/api/clientes", ORIGEM_ANGULAR,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "TRACE").getStatus().value()).isEqualTo(403);
	}

	@Test
	void preflightDePatchDaOrigemAprovadaEAceitoEDeOrigemNaoAprovadaERejeitado() {
		EntityExchangeResult<String> aprovado = enviar(HttpMethod.OPTIONS, "/api/servicos/1/ativacao",
				ORIGEM_ANGULAR,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH",
				HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type");

		assertThat(aprovado.getStatus().value()).isEqualTo(200);
		assertThat(aprovado.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
				.isEqualTo(ORIGEM_ANGULAR);
		assertThat(aprovado.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS))
				.contains("PATCH");

		EntityExchangeResult<String> rejeitado = enviar(HttpMethod.OPTIONS, "/api/servicos/1/ativacao",
				ORIGEM_NAO_APROVADA,
				HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH");
		assertThat(rejeitado.getStatus().value()).isEqualTo(403);
		assertThat(rejeitado.getResponseHeaders().containsHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isFalse();

		EntityExchangeResult<String> patchReal = enviar(HttpMethod.PATCH, "/api/servicos/1/ativacao",
				ORIGEM_NAO_APROVADA);
		assertThat(patchReal.getStatus().value()).isEqualTo(403);
		assertThat(patchReal.getResponseHeaders().containsHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isFalse();
	}

	@Test
	void rotasProtegidasContinuamExigindoAutenticacaoParaOrigemAprovada() {
		EntityExchangeResult<String> result = enviar(HttpMethod.GET, "/api/clientes", ORIGEM_ANGULAR);

		assertThat(result.getStatus().value()).isEqualTo(401);
		assertThat(result.getResponseHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
		// O 401 também leva o cabeçalho CORS, para o Angular conseguir ler a resposta
		assertThat(result.getResponseHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
				.isEqualTo(ORIGEM_ANGULAR);
	}

	@Test
	void configuracaoNaoUsaCuringasNemCredenciaisNemExposeCabecalhos() {
		CorsConfiguration configuration = ((UrlBasedCorsConfigurationSource) corsSource)
				.getCorsConfigurations().get("/api/**");

		assertThat(configuration.getAllowedOrigins()).containsExactly(ORIGEM_ANGULAR);
		assertThat(configuration.getAllowedMethods()).containsExactlyInAnyOrder("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
		assertThat(configuration.getAllowedHeaders()).containsExactlyInAnyOrder("Authorization", "Content-Type", "Accept", "Idempotency-Key");
		assertThat(configuration.getAllowCredentials()).isFalse();
		assertThat(configuration.getExposedHeaders()).isNullOrEmpty();
	}
}
