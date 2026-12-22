package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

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

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class LancamentoFinanceiroControllerIT {

	private static final String URL = "/api/lancamentos";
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
	private Long clienteAna;
	private Long servicoAna; // 100.00
	private Long agendamentoAna;
	private Long receitaAna;
	private Long despesaAna;
	private Long receitaBia;

	@BeforeEach
	void prepararDados() {
		limpar();
		cadastrarUsuaria("ana@exemplo.com");
		cadastrarUsuaria("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
		receitaAna = categoria(tokenAna, "Serviços");
		despesaAna = categoria(tokenAna, "Aluguel");
		receitaBia = categoria(tokenBia, "Serviços");
		clienteAna = criarRecurso("/api/clientes", tokenAna, "{\"nome\":\"Carla\",\"telefone\":\"11999990000\"}");
		servicoAna = criarRecurso("/api/servicos", tokenAna, "{\"nome\":\"Limpeza\",\"preco\":100.00,\"duracaoMinutos\":60}");
		String inicio = LocalDate.now(FUSO).plusDays(30).atTime(10, 0).atZone(FUSO).toOffsetDateTime()
				.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
		agendamentoAna = criarRecurso("/api/agendamentos", tokenAna,
				"{\"clienteId\":%d,\"dataHoraInicio\":\"%s\",\"servicoIds\":[%d]}".formatted(clienteAna, inicio, servicoAna));
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM operacao_idempotente");
		jdbc.update("DELETE FROM lancamento_status_historico");
		jdbc.update("DELETE FROM lancamento_financeiro");
		jdbc.update("DELETE FROM despesa_recorrente");
		jdbc.update("DELETE FROM categoria_financeira");
		jdbc.update("DELETE FROM agendamento_status_historico");
		jdbc.update("DELETE FROM agendamento_servico");
		jdbc.update("DELETE FROM agendamento");
		jdbc.update("DELETE FROM servico");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	// ---------- Infraestrutura ----------

	private void cadastrarUsuaria(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":\"Usuária\",\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(201);
	}

	private String login(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange().returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return jsonMapper.readTree(result.getResponseBody()).get("accessToken").asString();
	}

	// Operações que registram pagamento exigem Idempotency-Key; os testes que não tratam disso recebem uma chave nova
	private Resposta enviar(HttpMethod metodo, String uri, String token, String corpo) {
		boolean exigeChave = metodo == HttpMethod.POST || uri.endsWith("/pagamento")
				|| (metodo == HttpMethod.PATCH && corpo != null && corpo.contains("\"CANCELADO\""));
		return enviar(metodo, uri, token, corpo, exigeChave ? java.util.UUID.randomUUID().toString() : null);
	}

	private Resposta enviar(HttpMethod metodo, String uri, String token, String corpo, String chave) {
		RestTestClient.RequestBodySpec spec = client.method(metodo).uri(uri);
		if (token != null) {
			spec = spec.header("Authorization", "Bearer " + token);
		}
		if (chave != null) {
			spec = spec.header("Idempotency-Key", chave);
		}
		if (corpo != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON);
			spec.body(corpo);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
		return new Resposta(result.getStatus().value(), result.getResponseBody(), jsonMapper);
	}

	private Long criarRecurso(String uri, String token, String corpo) {
		Resposta r = enviar(HttpMethod.POST, uri, token, corpo);
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		return r.json().get("id").asLong();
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

	private static String depois(int dias) {
		return LocalDate.now(FUSO).plusDays(dias).toString();
	}

	private String pendente(String tipo, Long categoria, String valor) {
		return """
				{"tipo":"%s","categoriaId":%d,"descricao":"Atendimento","valor":%s,"dataVencimento":"%s"}"""
				.formatted(tipo, categoria, valor, depois(5));
	}

	private String paga(String tipo, Long categoria, String valor, String extra) {
		return """
				{"tipo":"%s","status":"PAGO","categoriaId":%d,"descricao":"Atendimento","valor":%s,
				 "dataPagamento":"%s","formaPagamento":"PIX"%s}""".formatted(tipo, categoria, valor, hoje(), extra);
	}

	private Long criarPendente(String tipo, Long categoria, String valor) {
		return criarRecurso(URL, tokenAna, pendente(tipo, categoria, valor));
	}

	private long contar() {
		return jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro", Long.class);
	}

	// ---------- Autenticação e isolamento ----------

	@Test
	void requisicoesSemTokenOuComTokenInvalidoRetornam401() {
		Long id = criarPendente("RECEITA", receitaAna, "10.00");
		for (String token : new String[] { null, "token.invalido.xyz" }) {
			assertThat(enviar(HttpMethod.GET, URL, token, null).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.POST, URL, token, pendente("RECEITA", receitaAna, "10")).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.GET, URL + "/" + id, token, null).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PUT, URL + "/" + id, token, "{}").status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", token, "{}").status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/cancelamento", token, "{}").status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.GET, URL + "/" + id + "/historico", token, null).status()).isEqualTo(401);
		}
		assertThat(contar()).isEqualTo(1);
	}

	@Test
	void lancamentoDeOutraUsuariaOuInexistenteRetorna404EOutraUsuariaNaoVeNaListagem() {
		Long id = criarPendente("RECEITA", receitaAna, "10.00");
		String edicao = "{\"descricao\":\"x\",\"valor\":1,\"dataVencimento\":\"%s\",\"categoriaId\":%d}"
				.formatted(depois(1), receitaBia);

		for (Long alvo : new Long[] { id, Long.MAX_VALUE, 0L }) {
			assertThat(enviar(HttpMethod.GET, URL + "/" + alvo, tokenBia, null).status()).isEqualTo(404);
			assertThat(enviar(HttpMethod.GET, URL + "/" + alvo + "/historico", tokenBia, null).status()).isEqualTo(404);
			assertThat(enviar(HttpMethod.PUT, URL + "/" + alvo, tokenBia, edicao).status()).isEqualTo(404);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + alvo + "/pagamento", tokenBia,
					"{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(hoje())).status()).isEqualTo(404);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + alvo + "/cancelamento", tokenBia, "{}").status())
					.isEqualTo(404);
		}
		Resposta lista = enviar(HttpMethod.GET, URL, tokenBia, null);
		assertThat(lista.json().get("totalElementos").asLong()).isZero();
		assertThat(jdbc.queryForObject("SELECT status FROM lancamento_financeiro WHERE id = ?", String.class, id))
				.isEqualTo("PENDENTE");
	}

	@Test
	void usuarioIdNoCorpoEhIgnoradoEOLancamentoPertenceAQuemAutenticou() {
		Resposta r = enviar(HttpMethod.POST, URL, tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"x","valor":10,"dataVencimento":"%s","usuarioId":999}"""
				.formatted(receitaAna, depois(2)));

		assertThat(r.status()).isEqualTo(201);
		assertThat(r.json().has("usuarioId")).isFalse();
		assertThat(jdbc.queryForObject("SELECT u.email FROM lancamento_financeiro l JOIN usuario u ON u.id = l.usuario_id",
				String.class)).isEqualTo("ana@exemplo.com");
	}

	// ---------- Criação ----------

	@Test
	void criaPendenteERetorna201ComEstruturaCompleta() {
		Resposta r = enviar(HttpMethod.POST, URL, tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"  Atendimento  ","valor":80.5,"dataVencimento":"%s",
				 "observacoes":"  obs ","agendamentoId":%d}""".formatted(receitaAna, depois(3), agendamentoAna));

		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		JsonNode j = r.json();
		assertThat(j.get("id").asLong()).isPositive();
		assertThat(j.get("tipo").asString()).isEqualTo("RECEITA");
		assertThat(j.get("status").asString()).isEqualTo("PENDENTE");
		assertThat(j.get("descricao").asString()).isEqualTo("Atendimento");
		assertThat(j.get("valor").decimalValue()).isEqualByComparingTo("80.50");
		assertThat(j.get("categoriaNome").asString()).isEqualTo("Serviços");
		assertThat(j.get("agendamentoId").asLong()).isEqualTo(agendamentoAna);
		assertThat(j.get("clienteId").asLong()).isEqualTo(clienteAna);
		assertThat(j.get("clienteNome").asString()).isEqualTo("Carla");
		assertThat(j.get("observacoes").asString()).isEqualTo("obs");
		assertThat(j.get("dataPagamento").isNull()).isTrue();
		assertThat(j.get("dataCriacao").isNull()).isFalse();
	}

	@Test
	void dadosInvalidosRetornam400SemCriarNada() {
		String[] invalidos = {
				"{}",
				pendente("RECEITA", receitaAna, "0"),
				pendente("RECEITA", receitaAna, "-5"),
				pendente("RECEITA", receitaAna, "10.005"),
				pendente("RECEITA", receitaAna, "123456789.00"),
				pendente("ESTORNO", receitaAna, "10"),
				pendente("RECEITA", despesaAna, "10"), // tipo da categoria diferente
				pendente("DESPESA", receitaAna, "10"),
				"{\"tipo\":\"RECEITA\",\"categoriaId\":%d,\"descricao\":\"x\",\"valor\":10}".formatted(receitaAna), // sem vencimento
				"{\"tipo\":\"RECEITA\",\"categoriaId\":%d,\"descricao\":\"\",\"valor\":10,\"dataVencimento\":\"%s\"}"
						.formatted(receitaAna, depois(1)),
				"{\"tipo\":\"RECEITA\",\"categoriaId\":%d,\"descricao\":\"%s\",\"valor\":10,\"dataVencimento\":\"%s\"}"
						.formatted(receitaAna, "x".repeat(151), depois(1)),
				"{\"tipo\":\"RECEITA\",\"status\":\"CANCELADO\",\"categoriaId\":%d,\"descricao\":\"x\",\"valor\":10,\"dataVencimento\":\"%s\"}"
						.formatted(receitaAna, depois(1)),
				pendente("RECEITA", receitaAna, "10").replace("}", ",\"formaPagamento\":\"PIX\"}"),
				pendente("RECEITA", receitaAna, "10").replace("}", ",\"dataPagamento\":\"" + hoje() + "\"}"),
				pendente("DESPESA", despesaAna, "10").replace("}", ",\"clienteId\":" + clienteAna + "}"),
				pendente("DESPESA", despesaAna, "10").replace("}", ",\"agendamentoId\":" + agendamentoAna + "}"),
				pendente("RECEITA", receitaAna, "10").replace("}",
						",\"agendamentoId\":" + agendamentoAna + ",\"clienteId\":" + clienteAna + "}"),
				pendente("RECEITA", receitaAna, "10").replace("\"dataVencimento\":\"" + depois(5) + "\"",
						"\"dataVencimento\":\"31/12/2026\""),
				"{\"tipo\":",
		};
		for (String corpo : invalidos) {
			Resposta r = enviar(HttpMethod.POST, URL, tokenAna, corpo);
			assertThat(r.status()).as(corpo).isEqualTo(400);
			assertThat(r.json().get("status").asInt()).isEqualTo(400);
			assertThat(r.json().get("message").asString()).isNotBlank();
		}
		assertThat(contar()).isZero();
	}

	@Test
	void pagoExigeDataFormaEValoresValidos() {
		String semData = "{\"tipo\":\"RECEITA\",\"status\":\"PAGO\",\"categoriaId\":%d,\"descricao\":\"x\",\"valor\":10,\"formaPagamento\":\"PIX\"}"
				.formatted(receitaAna);
		String semForma = "{\"tipo\":\"RECEITA\",\"status\":\"PAGO\",\"categoriaId\":%d,\"descricao\":\"x\",\"valor\":10,\"dataPagamento\":\"%s\"}"
				.formatted(receitaAna, hoje());
		String futura = paga("RECEITA", receitaAna, "10", "").replace(hoje(), depois(1));
		String formaInvalida = paga("RECEITA", receitaAna, "10", "").replace("PIX", "CARTAO_DE_CREDITO");
		String formaInexistente = paga("RECEITA", receitaAna, "10", "").replace("PIX", "BOLETO");

		for (String corpo : new String[] { semData, semForma, futura, formaInvalida, formaInexistente }) {
			assertThat(enviar(HttpMethod.POST, URL, tokenAna, corpo).status()).as(corpo).isEqualTo(400);
		}
		for (String forma : new String[] { "PIX", "DINHEIRO", "CARTAO_DEBITO", "CARTAO_CREDITO", "TRANSFERENCIA" }) {
			assertThat(enviar(HttpMethod.POST, URL, tokenAna,
					paga("RECEITA", receitaAna, "10", "").replace("PIX", forma)).status()).as(forma).isEqualTo(201);
		}
		assertThat(contar()).isEqualTo(5);
	}

	@Test
	void categoriaOuReferenciasDeOutraUsuariaRetornam404() {
		assertThat(enviar(HttpMethod.POST, URL, tokenAna, pendente("RECEITA", receitaBia, "10")).status())
				.isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, URL, tokenBia,
				pendente("RECEITA", receitaBia, "10").replace("}", ",\"agendamentoId\":" + agendamentoAna + "}"))
				.status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, URL, tokenBia,
				pendente("RECEITA", receitaBia, "10").replace("}", ",\"clienteId\":" + clienteAna + "}"))
				.status()).isEqualTo(404);
		assertThat(contar()).isZero();
	}

	@Test
	void categoriaInativaRetorna400() {
		assertThat(enviar(HttpMethod.PATCH, "/api/categorias-financeiras/" + receitaAna + "/ativacao", tokenAna,
				"{\"ativa\":false}").status()).isEqualTo(200);

		assertThat(enviar(HttpMethod.POST, URL, tokenAna, pendente("RECEITA", receitaAna, "10")).status())
				.isEqualTo(400);
	}

	// ---------- Saldo e pagamento ----------

	@Test
	void pagamentoDiretoAcimaDoSaldoRetorna409EPendenteNaoConsomeSaldo() {
		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				pendente("RECEITA", receitaAna, "500").replace("}", ",\"agendamentoId\":" + agendamentoAna + "}"))
				.status()).isEqualTo(201);
		String extra = ",\"agendamentoId\":" + agendamentoAna;

		assertThat(enviar(HttpMethod.POST, URL, tokenAna, paga("RECEITA", receitaAna, "60.00", extra)).status())
				.isEqualTo(201);
		Resposta excede = enviar(HttpMethod.POST, URL, tokenAna, paga("RECEITA", receitaAna, "40.01", extra));
		assertThat(excede.status()).isEqualTo(409);
		assertThat(excede.json().get("error").asString()).isEqualTo("Conflict");
		assertThat(enviar(HttpMethod.POST, URL, tokenAna, paga("RECEITA", receitaAna, "40.00", extra)).status())
				.isEqualTo(201);
		assertThat(contar()).isEqualTo(3);
	}

	@Test
	void receitaDeAgendamentoCanceladoRetorna409() {
		assertThat(enviar(HttpMethod.PATCH, "/api/agendamentos/" + agendamentoAna + "/status", tokenAna,
				"{\"status\":\"CANCELADO\"}").status()).isEqualTo(200);

		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				pendente("RECEITA", receitaAna, "10").replace("}", ",\"agendamentoId\":" + agendamentoAna + "}"))
				.status()).isEqualTo(409);
	}

	@Test
	void pagaPendenteERegistraHistoricoEPagamentoDuploRetorna409() {
		Long id = criarPendente("RECEITA", receitaAna, "40.00");
		String corpo = "{\"dataPagamento\":\"%s\",\"formaPagamento\":\"CARTAO_DEBITO\"}".formatted(hoje());

		Resposta paga = enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna, corpo);

		assertThat(paga.status()).isEqualTo(200);
		assertThat(paga.json().get("status").asString()).isEqualTo("PAGO");
		assertThat(paga.json().get("formaPagamento").asString()).isEqualTo("CARTAO_DEBITO");
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna, corpo).status()).isEqualTo(409);
		Resposta historico = enviar(HttpMethod.GET, URL + "/" + id + "/historico", tokenAna, null);
		assertThat(historico.status()).isEqualTo(200);
		assertThat(historico.json().size()).isEqualTo(2);
		assertThat(historico.json().get(1).get("tipoEvento").asString()).isEqualTo("TRANSICAO_STATUS");
		assertThat(historico.json().get(1).get("statusNovo").asString()).isEqualTo("PAGO");
		assertThat(historico.json().get(1).get("origem").asString()).isEqualTo("USUARIO");
	}

	@Test
	void pagamentoComDadosInvalidosRetorna400() {
		Long id = criarPendente("RECEITA", receitaAna, "40.00");
		for (String corpo : new String[] { "{}", "{\"dataPagamento\":\"%s\"}".formatted(hoje()),
				"{\"formaPagamento\":\"PIX\"}",
				"{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(depois(1)),
				"{\"dataPagamento\":\"%s\",\"formaPagamento\":\"CARTAO_DE_CREDITO\"}".formatted(hoje()), "" }) {
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna, corpo).status())
					.as(corpo).isEqualTo(400);
		}
		assertThat(jdbc.queryForObject("SELECT status FROM lancamento_financeiro WHERE id = ?", String.class, id))
				.isEqualTo("PENDENTE");
	}

	// ---------- Idempotência ----------

	@Test
	void idempotencyKeyNaCriacaoPagaRepeteOResultadoEConflitaComOutraRequisicao() {
		String chave = UUID.randomUUID().toString();
		String corpo = paga("RECEITA", receitaAna, "30.00", ",\"agendamentoId\":" + agendamentoAna);

		Resposta primeira = enviar(HttpMethod.POST, URL, tokenAna, corpo, chave);
		Resposta repetida = enviar(HttpMethod.POST, URL, tokenAna, corpo, chave);
		Resposta diferente = enviar(HttpMethod.POST, URL, tokenAna,
				paga("RECEITA", receitaAna, "31.00", ",\"agendamentoId\":" + agendamentoAna), chave);

		assertThat(primeira.status()).isEqualTo(201);
		assertThat(repetida.status()).isEqualTo(201);
		assertThat(repetida.json().get("id").asLong()).isEqualTo(primeira.json().get("id").asLong());
		assertThat(diferente.status()).isEqualTo(409);
		assertThat(contar()).isEqualTo(1);
		// Outra usuária pode reutilizar o mesmo valor de chave
		assertThat(enviar(HttpMethod.POST, URL, tokenBia, paga("RECEITA", receitaBia, "30.00", ""), chave).status())
				.isEqualTo(201);
	}

	@Test
	void idempotencyKeyNoPagamentoDePendenteNaoPagaDuasVezes() {
		Long id = criarPendente("RECEITA", receitaAna, "40.00");
		String chave = UUID.randomUUID().toString();
		String corpo = "{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(hoje());

		Resposta primeira = enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna, corpo, chave);
		Resposta repetida = enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna, corpo, chave);
		Resposta outro = enviar(HttpMethod.PATCH, URL + "/" + criarPendente("RECEITA", receitaAna, "5.00")
				+ "/pagamento", tokenAna, corpo, chave);

		assertThat(primeira.status()).isEqualTo(200);
		assertThat(repetida.status()).isEqualTo(200);
		assertThat(repetida.json().get("id").asLong()).isEqualTo(id);
		assertThat(outro.status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id + "/historico", tokenAna, null).json().size()).isEqualTo(2);
	}

	@Test
	void idempotencyKeyInvalidaRetorna400() {
		for (String chave : new String[] { "nao-e-uuid", "123" }) {
			assertThat(enviar(HttpMethod.POST, URL, tokenAna, paga("RECEITA", receitaAna, "10", ""), chave).status())
					.as(chave).isEqualTo(400);
		}
		assertThat(contar()).isZero();
	}

	// ---------- Edição e cancelamento ----------

	@Test
	void editaPendenteERegistraAlteracoesNoHistorico() {
		Long id = criarPendente("RECEITA", receitaAna, "40.00");
		String corpo = "{\"descricao\":\"Novo\",\"valor\":45.5,\"dataVencimento\":\"%s\",\"categoriaId\":%d,\"observacoes\":\"x\",\"clienteId\":%d}"
				.formatted(depois(8), receitaAna, clienteAna);

		Resposta r = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, corpo);

		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("descricao").asString()).isEqualTo("Novo");
		assertThat(r.json().get("clienteNome").asString()).isEqualTo("Carla");
		JsonNode evento = enviar(HttpMethod.GET, URL + "/" + id + "/historico", tokenAna, null).json().get(1);
		assertThat(evento.get("tipoEvento").asString()).isEqualTo("EDICAO");
		assertThat(evento.get("alteracoes").get("valor").get("de").asString()).isEqualTo("40.00");
		assertThat(evento.get("alteracoes").get("valor").get("para").asString()).isEqualTo("45.50");
	}

	@Test
	void edicaoInvalidaOuDeLancamentoNaoPendente() {
		Long id = criarPendente("RECEITA", receitaAna, "40.00");
		String valido = "{\"descricao\":\"Novo\",\"valor\":45,\"dataVencimento\":\"%s\",\"categoriaId\":%d}"
				.formatted(depois(8), receitaAna);

		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, "{}").status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, valido.replace("\"valor\":45", "\"valor\":-1")).status())
				.isEqualTo(400);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, valido.replace("}", ",\"tipo\":\"DESPESA\"}"))
				.status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				valido.replace("}", ",\"agendamentoId\":" + agendamentoAna + "}")).status()).isEqualTo(400);
		String categoriaDeOutroTipo = "{\"descricao\":\"Novo\",\"valor\":45,\"dataVencimento\":\"%s\",\"categoriaId\":%d}"
				.formatted(depois(8), despesaAna);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, categoriaDeOutroTipo).status()).isEqualTo(400);

		enviar(HttpMethod.PATCH, URL + "/" + id + "/pagamento", tokenAna,
				"{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(hoje()));
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, valido).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).json().get("descricao").asString())
				.isEqualTo("Atendimento");
	}

	@Test
	void cancelaPendenteComOuSemMotivoENaoCancelaDeNovoNemPago() {
		Long semCorpo = criarPendente("RECEITA", receitaAna, "10.00");
		Long comMotivo = criarPendente("DESPESA", despesaAna, "20.00");
		Long paga = criarRecurso(URL, tokenAna, paga("RECEITA", receitaAna, "10.00", ""));

		Resposta a = enviar(HttpMethod.PATCH, URL + "/" + semCorpo + "/cancelamento", tokenAna, null);
		Resposta b = enviar(HttpMethod.PATCH, URL + "/" + comMotivo + "/cancelamento", tokenAna,
				"{\"motivo\":\"Desistência\"}");

		assertThat(a.status()).as(a.corpo()).isEqualTo(200);
		assertThat(a.json().get("status").asString()).isEqualTo("CANCELADO");
		assertThat(a.json().get("motivoCancelamento").isNull()).isTrue();
		assertThat(a.json().get("dataCancelamento").isNull()).isFalse();
		assertThat(b.json().get("motivoCancelamento").asString()).isEqualTo("Desistência");
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + semCorpo + "/cancelamento", tokenAna, null).status())
				.isEqualTo(409);
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + paga + "/cancelamento", tokenAna, "{}").status())
				.isEqualTo(409);
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + comMotivo + "/cancelamento", tokenAna,
				"{\"motivo\":\"" + "x".repeat(501) + "\"}").status()).isEqualTo(400);
		assertThat(contar()).isEqualTo(3);
	}

	@Test
	void naoExisteExclusaoDeLancamentos() {
		Long id = criarPendente("RECEITA", receitaAna, "10.00");

		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null).status()).isEqualTo(405);
		assertThat(contar()).isEqualTo(1);
	}

	// ---------- Listagem ----------

	@Test
	void listaComFiltrosEPaginacaoEFormatoPadrao() {
		criarPendente("RECEITA", receitaAna, "10.00");
		criarPendente("DESPESA", despesaAna, "20.00");
		criarRecurso(URL, tokenAna, paga("RECEITA", receitaAna, "30.00", ""));

		Resposta todos = enviar(HttpMethod.GET, URL, tokenAna, null);
		assertThat(todos.status()).isEqualTo(200);
		assertThat(todos.json().get("totalElementos").asLong()).isEqualTo(3);
		assertThat(todos.json().get("pagina").asInt()).isZero();
		assertThat(todos.json().get("tamanho").asInt()).isEqualTo(20);
		assertThat(todos.json().get("conteudo").size()).isEqualTo(3);

		assertThat(enviar(HttpMethod.GET, URL + "?tipo=DESPESA", tokenAna, null).json().get("totalElementos").asLong())
				.isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, URL + "?status=PAGO", tokenAna, null).json().get("totalElementos").asLong())
				.isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, URL + "?categoriaId=" + receitaAna, tokenAna, null).json()
				.get("totalElementos").asLong()).isEqualTo(2);
		assertThat(enviar(HttpMethod.GET, URL + "?vencimentoInicio=" + depois(5) + "&vencimentoFim=" + depois(5),
				tokenAna, null).json().get("totalElementos").asLong()).isEqualTo(2);
		assertThat(enviar(HttpMethod.GET, URL + "?pagamentoInicio=" + hoje() + "&pagamentoFim=" + hoje(), tokenAna,
				null).json().get("totalElementos").asLong()).isEqualTo(1);
		Resposta pagina = enviar(HttpMethod.GET, URL + "?pagina=1&tamanho=2", tokenAna, null);
		assertThat(pagina.json().get("conteudo").size()).isEqualTo(1);
		assertThat(pagina.json().get("totalPaginas").asInt()).isEqualTo(2);
	}

	@Test
	void listagemRejeitaParametrosInvalidosCom400() {
		for (String consulta : new String[] { "?tamanho=101", "?tamanho=0", "?pagina=-1", "?tipo=XYZ", "?status=XYZ",
				"?vencimentoInicio=ontem", "?vencimentoInicio=" + depois(2) + "&vencimentoFim=" + depois(1),
				"?categoriaId=abc" }) {
			assertThat(enviar(HttpMethod.GET, URL + consulta, tokenAna, null).status()).as(consulta).isEqualTo(400);
		}
		assertThat(enviar(HttpMethod.GET, URL + "?tamanho=100", tokenAna, null).status()).isEqualTo(200);
	}
}
