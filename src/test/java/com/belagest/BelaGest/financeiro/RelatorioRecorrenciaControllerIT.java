package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.belagest.BelaGest.support.PostgresTestConfig;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Contratos HTTP dos relatórios e das despesas recorrentes: rotas, validação, 404 e isolamento. */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class RelatorioRecorrenciaControllerIT {

	private static final String SENHA = "SenhaSegura123";
	private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

	private record Resposta(int status, String corpo, JsonMapper mapper) {

		JsonNode json() {
			return mapper.readTree(corpo);
		}
	}

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper jsonMapper;

	private String tokenAna;
	private String tokenBia;
	private Long receitaAna;
	private Long despesaAna;

	@BeforeEach
	void prepararDados() {
		limpar();
		cadastrar("ana@exemplo.com");
		cadastrar("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
		receitaAna = categoria(tokenAna, "Serviços");
		despesaAna = categoria(tokenAna, "Aluguel");
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM operacao_idempotente");
		jdbc.update("DELETE FROM lancamento_status_historico");
		jdbc.update("DELETE FROM lancamento_financeiro");
		jdbc.update("DELETE FROM despesa_recorrente");
		jdbc.update("DELETE FROM categoria_financeira");
		jdbc.update("DELETE FROM usuario");
	}

	private void cadastrar(String email) {
		client.post().uri("/api/usuarios").contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":\"Usuária\",\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange().returnResult(String.class);
	}

	private String login(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange().returnResult(String.class);
		return jsonMapper.readTree(result.getResponseBody()).get("accessToken").asString();
	}

	private Resposta enviar(HttpMethod metodo, String uri, String token, String corpo) {
		RestTestClient.RequestBodySpec spec = client.method(metodo).uri(uri);
		if (token != null) {
			spec = spec.header("Authorization", "Bearer " + token);
		}
		if (corpo != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON);
			spec.body(corpo);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
		return new Resposta(result.getStatus().value(), result.getResponseBody(), jsonMapper);
	}

	private Long categoria(String token, String nome) {
		for (JsonNode c : enviar(HttpMethod.GET, "/api/categorias-financeiras", token, null).json()) {
			if (c.get("nome").asString().equals(nome)) {
				return c.get("id").asLong();
			}
		}
		throw new IllegalStateException(nome);
	}

	private static String hoje() {
		return LocalDate.now(FUSO).toString();
	}

	private String recorrencia(Long categoria, String valor, int dia) {
		return """
				{"descricao":"Aluguel","valor":%s,"categoriaId":%d,"diaVencimento":%d,"dataInicio":"2026-01-01"}"""
				.formatted(valor, categoria, dia);
	}

	// ---------- Relatórios ----------

	@Test
	void resumoECategoriasRespondemNoMesCorrenteEAsRotasNaoColidemComOId() {
		enviar(HttpMethod.POST, "/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"Atendimento","valor":80,"dataVencimento":"%s"}"""
				.formatted(receitaAna, LocalDate.now(FUSO).minusDays(2)));

		Resposta resumo = enviar(HttpMethod.GET, "/api/lancamentos/resumo", tokenAna, null);
		Resposta categorias = enviar(HttpMethod.GET, "/api/lancamentos/relatorio/categorias", tokenAna, null);
		Resposta aReceber = enviar(HttpMethod.GET, "/api/lancamentos/a-receber?vencimento=VENCIDO", tokenAna, null);

		assertThat(resumo.status()).as(resumo.corpo()).isEqualTo(200);
		assertThat(resumo.json().get("inicio").asString()).isEqualTo(LocalDate.now(FUSO).withDayOfMonth(1).toString());
		assertThat(resumo.json().get("aReceberVencido").decimalValue()).isEqualByComparingTo("80.00");
		assertThat(resumo.json().get("receitaBruta").decimalValue()).isEqualByComparingTo("0");
		assertThat(categorias.status()).isEqualTo(200);
		assertThat(categorias.json().get("categorias")).isEmpty();
		assertThat(aReceber.status()).isEqualTo(200);
		assertThat(aReceber.json().get("totalElementos").asLong()).isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, "/api/lancamentos/a-pagar", tokenAna, null).json().get("totalElementos")
				.asLong()).isZero();
		// Outra usuária não vê nada
		assertThat(enviar(HttpMethod.GET, "/api/lancamentos/a-receber", tokenBia, null).json().get("totalElementos")
				.asLong()).isZero();
	}

	@Test
	void parametrosInvalidosDeRelatoriosRetornam400ESemTokenRetorna401() {
		String[] invalidas = {
				"/api/lancamentos/resumo?inicio=2026-02-01&fim=2026-01-01",
				"/api/lancamentos/resumo?inicio=2026-01-01",
				"/api/lancamentos/resumo?inicio=2025-01-01&fim=2026-01-02",
				"/api/lancamentos/resumo?inicio=01/01/2026&fim=2026-01-02",
				"/api/lancamentos/relatorio/categorias?inicio=2026-02-01&fim=2026-01-01",
				"/api/lancamentos/a-receber?tamanho=101",
				"/api/lancamentos/a-pagar?pagina=-1",
				"/api/lancamentos/a-receber?vencimento=ONTEM",
				"/api/lancamentos?ordenarPor=senhaHash",
				"/api/lancamentos?ordenarPor=valor&direcao=lateral" };
		for (String uri : invalidas) {
			Resposta r = enviar(HttpMethod.GET, uri, tokenAna, null);
			assertThat(r.status()).as(uri).isEqualTo(400);
			assertThat(r.json().get("status").asInt()).isEqualTo(400);
		}
		assertThat(enviar(HttpMethod.GET, "/api/lancamentos/resumo", null, null).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.GET, "/api/lancamentos?ordenarPor=valor&direcao=desc", tokenAna, null).status())
				.isEqualTo(200);
	}

	// ---------- Despesas recorrentes ----------

	@Test
	void ciclodeVidaDaRecorrenciaViaHttp() {
		Resposta criada = enviar(HttpMethod.POST, "/api/despesas-recorrentes", tokenAna, recorrencia(despesaAna, "1500.00", 10));
		assertThat(criada.status()).as(criada.corpo()).isEqualTo(201);
		Long id = criada.json().get("id").asLong();
		assertThat(criada.json().get("antecedenciaDias").asInt()).isEqualTo(5);
		assertThat(criada.json().get("ativa").asBoolean()).isTrue();
		assertThat(criada.json().get("competenciaInicio").asString()).isEqualTo("2026-01-01");

		assertThat(enviar(HttpMethod.GET, "/api/despesas-recorrentes", tokenAna, null).json()).hasSize(1);
		assertThat(enviar(HttpMethod.GET, "/api/despesas-recorrentes/" + id, tokenAna, null).status()).isEqualTo(200);
		Resposta atualizada = enviar(HttpMethod.PUT, "/api/despesas-recorrentes/" + id, tokenAna,
				recorrencia(despesaAna, "1700.00", 12).replace("}", ",\"antecedenciaDias\":2}"));
		assertThat(atualizada.status()).isEqualTo(200);
		assertThat(atualizada.json().get("antecedenciaDias").asInt()).isEqualTo(2);
		assertThat(atualizada.json().get("valor").decimalValue()).isEqualByComparingTo("1700.00");

		Resposta desativada = enviar(HttpMethod.PATCH, "/api/despesas-recorrentes/" + id + "/desativacao", tokenAna, null);
		assertThat(desativada.status()).isEqualTo(200);
		assertThat(desativada.json().get("ativa").asBoolean()).isFalse();
		assertThat(enviar(HttpMethod.PATCH, "/api/despesas-recorrentes/" + id + "/desativacao", tokenAna, null).status())
				.isEqualTo(409);
		assertThat(enviar(HttpMethod.PUT, "/api/despesas-recorrentes/" + id, tokenAna,
				recorrencia(despesaAna, "1.00", 5)).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.DELETE, "/api/despesas-recorrentes/" + id, tokenAna, null).status())
				.isGreaterThanOrEqualTo(400);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM despesa_recorrente", Long.class)).isEqualTo(1);
	}

	@Test
	void recorrenciaInvalidaRetorna400OuNaoEncontradaRetorna404() {
		String[] invalidas = {
				recorrencia(despesaAna, "10.00", 0),
				recorrencia(despesaAna, "10.00", 29),
				recorrencia(despesaAna, "0", 10),
				recorrencia(despesaAna, "-5", 10),
				recorrencia(despesaAna, "10.001", 10),
				recorrencia(despesaAna, "10.00", 10).replace("}", ",\"antecedenciaDias\":29}"),
				recorrencia(despesaAna, "10.00", 10).replace("}", ",\"antecedenciaDias\":-1}"),
				recorrencia(despesaAna, "10.00", 10).replace("\"dataInicio\":\"2026-01-01\"", "\"dataInicio\":null"),
				recorrencia(receitaAna, "10.00", 10), // categoria de RECEITA
				recorrencia(despesaAna, "10.00", 10).replace("}", ",\"dataFim\":\"2025-12-01\"}") };
		for (String corpo : invalidas) {
			assertThat(enviar(HttpMethod.POST, "/api/despesas-recorrentes", tokenAna, corpo).status()).as(corpo)
					.isEqualTo(400);
		}
		// Categoria de outra usuária ou inexistente
		Long categoriaBia = categoria(tokenBia, "Aluguel");
		assertThat(enviar(HttpMethod.POST, "/api/despesas-recorrentes", tokenAna, recorrencia(categoriaBia, "10.00", 10))
				.status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, "/api/despesas-recorrentes", tokenAna,
				recorrencia(Long.MAX_VALUE, "10.00", 10)).status()).isEqualTo(404);

		Long id = enviar(HttpMethod.POST, "/api/despesas-recorrentes", tokenAna, recorrencia(despesaAna, "10.00", 10))
				.json().get("id").asLong();
		for (HttpMethod metodo : new HttpMethod[] { HttpMethod.GET, HttpMethod.PUT }) {
			assertThat(enviar(metodo, "/api/despesas-recorrentes/" + id, tokenBia,
					metodo == HttpMethod.PUT ? recorrencia(categoriaBia, "10.00", 10) : null).status()).isEqualTo(404);
		}
		assertThat(enviar(HttpMethod.PATCH, "/api/despesas-recorrentes/" + id + "/desativacao", tokenBia, null).status())
				.isEqualTo(404);
		assertThat(enviar(HttpMethod.GET, "/api/despesas-recorrentes", tokenBia, null).json()).isEmpty();
		assertThat(enviar(HttpMethod.GET, "/api/despesas-recorrentes", null, null).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.GET, "/api/despesas-recorrentes/" + id, tokenAna, null).json().get("ativa")
				.asBoolean()).isTrue();
	}
}
