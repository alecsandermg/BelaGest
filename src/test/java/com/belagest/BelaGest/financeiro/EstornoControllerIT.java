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

/** Contratos HTTP de estorno, correção e cancelamento com estornos: status, DTOs e erros. */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class EstornoControllerIT {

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
	private Long agendamentoAna; // total 100.00
	private Long receitaAna; // categoria

	@BeforeEach
	void prepararDados() {
		limpar();
		cadastrar("ana@exemplo.com");
		cadastrar("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
		receitaAna = categoriaDeReceita(tokenAna);
		clienteAna = criar("/api/clientes", tokenAna, "{\"nome\":\"Carla\",\"telefone\":\"11999990000\"}");
		Long servico = criar("/api/servicos", tokenAna, "{\"nome\":\"Limpeza\",\"preco\":100.00,\"duracaoMinutos\":60}");
		String inicio = LocalDate.now(FUSO).plusDays(30).atTime(10, 0).atZone(FUSO).toOffsetDateTime()
				.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
		agendamentoAna = criar("/api/agendamentos", tokenAna,
				"{\"clienteId\":%d,\"dataHoraInicio\":\"%s\",\"servicoIds\":[%d]}".formatted(clienteAna, inicio, servico));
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

	private void cadastrar(String email) {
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
		return jsonMapper.readTree(result.getResponseBody()).get("accessToken").asString();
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

	private Long criar(String uri, String token, String corpo) {
		Resposta r = enviar(HttpMethod.POST, uri, token, corpo, UUID.randomUUID().toString());
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		return r.json().get("id").asLong();
	}

	private Long categoriaDeReceita(String token) {
		for (JsonNode c : enviar(HttpMethod.GET, "/api/categorias-financeiras", token, null, null).json()) {
			if (c.get("nome").asString().equals("Serviços")) {
				return c.get("id").asLong();
			}
		}
		throw new IllegalStateException();
	}

	private static String hoje() {
		return LocalDate.now(FUSO).toString();
	}

	private Long receitaPaga(String valor) {
		return criar("/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","status":"PAGO","categoriaId":%d,"descricao":"Atendimento","valor":%s,
				 "dataPagamento":"%s","formaPagamento":"PIX","agendamentoId":%d}"""
				.formatted(receitaAna, valor, hoje(), agendamentoAna));
	}

	private static String estorno(String valor) {
		return """
				{"valorEstorno":%s,"dataPagamentoEstorno":"%s","formaPagamentoEstorno":"DINHEIRO"}"""
				.formatted(valor, hoje());
	}

	private static String correcao(String valor) {
		return """
				{"valorCorrecao":%s,"dataPagamentoCorrecao":"%s","formaPagamentoCorrecao":"PIX"}"""
				.formatted(valor, hoje());
	}

	private static String chave() {
		return UUID.randomUUID().toString();
	}

	private String statusDoAgendamento() {
		return jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, agendamentoAna);
	}

	private long contar(String sql) {
		return jdbc.queryForObject(sql, Long.class);
	}

	// ---------- Idempotency-Key obrigatória ----------

	@Test
	void operacoesQueRegistramPagamentoExigemIdempotencyKeyValida() {
		Long pendente = criar("/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"Atendimento","valor":10,"dataVencimento":"%s"}"""
				.formatted(receitaAna, LocalDate.now(FUSO).plusDays(3)));
		String paga = """
				{"tipo":"RECEITA","status":"PAGO","categoriaId":%d,"descricao":"Atendimento","valor":10,
				 "dataPagamento":"%s","formaPagamento":"PIX"}""".formatted(receitaAna, hoje());
		Long receita = receitaPaga("50.00");
		Long estorno = criar("/api/lancamentos/" + receita + "/estornos", tokenAna, estorno("10.00"));
		String pagamento = "{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(hoje());

		for (String invalida : new String[] { null, "", "abc", "123" }) {
			assertThat(enviar(HttpMethod.POST, "/api/lancamentos", tokenAna, paga, invalida).status())
					.as("criar pago: " + invalida).isEqualTo(400);
			assertThat(enviar(HttpMethod.PATCH, "/api/lancamentos/" + pendente + "/pagamento", tokenAna, pagamento,
					invalida).status()).as("pagar: " + invalida).isEqualTo(400);
			assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenAna,
					estorno("1.00"), invalida).status()).as("estornar: " + invalida).isEqualTo(400);
			assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + estorno + "/correcao", tokenAna,
					correcao("10.00"), invalida).status()).as("corrigir: " + invalida).isEqualTo(400);
			assertThat(enviar(HttpMethod.POST, "/api/agendamentos/" + agendamentoAna + "/cancelamento", tokenAna,
					"{}", invalida).status()).as("cancelar: " + invalida).isEqualTo(400);
		}
		// Lançamento pendente continua sem exigir chave
		assertThat(enviar(HttpMethod.POST, "/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"Pendente","valor":10,"dataVencimento":"%s"}"""
				.formatted(receitaAna, LocalDate.now(FUSO).plusDays(3)), null).status()).isEqualTo(201);
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isEqualTo(1);
		assertThat(statusDoAgendamento()).isEqualTo("AGENDADO");
	}

	// ---------- Estorno ----------

	@Test
	void estornaReceitaPagaComRespostaDeEstornoEReaproveitaChave() {
		Long receita = receitaPaga("100.00");
		String chave = chave();

		Resposta criado = enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenAna,
				estorno("30.00"), chave);
		Resposta repetido = enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenAna,
				estorno("30.00"), chave);

		assertThat(criado.status()).as(criado.corpo()).isEqualTo(201);
		JsonNode json = criado.json();
		assertThat(json.get("tipo").asString()).isEqualTo("ESTORNO");
		assertThat(json.get("status").asString()).isEqualTo("PAGO");
		assertThat(json.get("origemId").asLong()).isEqualTo(receita);
		assertThat(json.get("agendamentoId").asLong()).isEqualTo(agendamentoAna);
		assertThat(json.get("clienteId").asLong()).isEqualTo(clienteAna);
		assertThat(json.get("categoriaId").asLong()).isEqualTo(receitaAna);
		assertThat(json.get("valor").decimalValue()).isEqualByComparingTo("30.00");
		assertThat(repetido.status()).isEqualTo(201);
		assertThat(repetido.json().get("id").asLong()).isEqualTo(json.get("id").asLong());
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isEqualTo(1);

		Resposta outroPedido = enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenAna,
				estorno("31.00"), chave);
		assertThat(outroPedido.status()).isEqualTo(409);
		assertThat(outroPedido.json().get("status").asInt()).isEqualTo(409);
		assertThat(outroPedido.json().get("path").asString()).isEqualTo("/api/lancamentos/" + receita + "/estornos");
	}

	@Test
	void estornoInvalidoRetorna400ELimiteExcedidoRetorna409() {
		Long receita = receitaPaga("100.00");
		String uri = "/api/lancamentos/" + receita + "/estornos";
		String futuro = estorno("10.00").replace(hoje(), LocalDate.now(FUSO).plusDays(1).toString());

		for (String corpo : new String[] { estorno("0"), estorno("-5"), estorno("1.001"), futuro,
				"{\"valorEstorno\":10}", "{}",
				estorno("10.00").replace("DINHEIRO", "BOLETO") }) {
			assertThat(enviar(HttpMethod.POST, uri, tokenAna, corpo, chave()).status()).as(corpo).isEqualTo(400);
		}
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, estorno("100.01"), chave()).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, estorno("100.00"), chave()).status()).isEqualTo(201);
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, estorno("0.01"), chave()).status()).isEqualTo(409);
	}

	@Test
	void estornoDeOutraUsuariaOuInexistenteRetorna404ECorpoNaoDefineProprietaria() {
		Long receita = receitaPaga("100.00");
		Long idDaBia = jdbc.queryForObject("SELECT id FROM usuario WHERE email = 'bia@exemplo.com'", Long.class);

		assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenBia, estorno("10.00"),
				chave()).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + Long.MAX_VALUE + "/estornos", tokenAna,
				estorno("10.00"), chave()).status()).isEqualTo(404);
		// usuarioId no corpo é ignorado: a proprietária sempre vem do JWT
		Resposta r = enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", tokenBia,
				estorno("10.00").replace("{", "{\"usuarioId\":" + idDaBia + ","), chave());
		assertThat(r.status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/estornos", null, estorno("10.00"),
				chave()).status()).isEqualTo(401);
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isZero();
	}

	@Test
	void estornoNaoPodeSerCanceladoNemPagoNovamenteNemEditado() {
		Long receita = receitaPaga("100.00");
		Long estorno = criar("/api/lancamentos/" + receita + "/estornos", tokenAna, estorno("10.00"));
		String uri = "/api/lancamentos/" + estorno;

		assertThat(enviar(HttpMethod.PATCH, uri + "/cancelamento", tokenAna, "{}", null).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.PATCH, uri + "/pagamento", tokenAna,
				"{\"dataPagamento\":\"%s\",\"formaPagamento\":\"PIX\"}".formatted(hoje()), chave()).status())
				.isEqualTo(409);
		assertThat(enviar(HttpMethod.PUT, uri, tokenAna, "{\"descricao\":\"x\",\"valor\":1,\"dataVencimento\":\"%s\",\"categoriaId\":%d}"
				.formatted(LocalDate.now(FUSO).plusDays(1), receitaAna), null).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.DELETE, uri, tokenAna, null, null).status()).isGreaterThanOrEqualTo(400);
		assertThat(enviar(HttpMethod.GET, uri, tokenAna, null, null).json().get("status").asString()).isEqualTo("PAGO");
	}

	// ---------- Correção ----------

	@Test
	void corrigeEstornoCriandoReceitaCompensatoriaEUmaSoVez() {
		Long receita = receitaPaga("100.00");
		Long estorno = criar("/api/lancamentos/" + receita + "/estornos", tokenAna, estorno("40.00"));
		String uri = "/api/lancamentos/" + estorno + "/correcao";
		String chave = chave();

		Resposta criada = enviar(HttpMethod.POST, uri, tokenAna, correcao("40.00"), chave);
		Resposta repetida = enviar(HttpMethod.POST, uri, tokenAna, correcao("40.00"), chave);
		Resposta duplicada = enviar(HttpMethod.POST, uri, tokenAna, correcao("40.00"), chave());

		assertThat(criada.status()).as(criada.corpo()).isEqualTo(201);
		assertThat(criada.json().get("tipo").asString()).isEqualTo("RECEITA");
		assertThat(criada.json().get("status").asString()).isEqualTo("PAGO");
		assertThat(criada.json().get("corrigeId").asLong()).isEqualTo(estorno);
		assertThat(criada.json().get("formaPagamento").asString()).isEqualTo("PIX");
		assertThat(criada.json().get("agendamentoId").asLong()).isEqualTo(agendamentoAna);
		assertThat(repetida.json().get("id").asLong()).isEqualTo(criada.json().get("id").asLong());
		assertThat(duplicada.status()).isEqualTo(409);
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id IS NOT NULL")).isEqualTo(1);
	}

	@Test
	void correcaoInvalidaOuAlheiaRetornaErroPadronizado() {
		Long receita = receitaPaga("100.00");
		Long estorno = criar("/api/lancamentos/" + receita + "/estornos", tokenAna, estorno("40.00"));
		String uri = "/api/lancamentos/" + estorno + "/correcao";

		assertThat(enviar(HttpMethod.POST, uri, tokenAna, correcao("39.00"), chave()).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, "{}", chave()).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, uri, tokenBia, correcao("40.00"), chave()).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, "/api/lancamentos/" + receita + "/correcao", tokenAna, correcao("100.00"),
				chave()).status()).isEqualTo(409);
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id IS NOT NULL")).isZero();
	}

	// ---------- Agendamento: receitas estornáveis e cancelamento ----------

	@Test
	void listaReceitasEstornaveisDoAgendamento() {
		Long a = receitaPaga("60.00");
		receitaPaga("40.00");
		criar("/api/lancamentos/" + a + "/estornos", tokenAna, estorno("25.00"));
		String uri = "/api/agendamentos/" + agendamentoAna + "/receitas-estornaveis";

		Resposta r = enviar(HttpMethod.GET, uri, tokenAna, null, null);

		assertThat(r.status()).isEqualTo(200);
		JsonNode primeira = r.json().get(0);
		assertThat(r.json()).hasSize(2);
		assertThat(primeira.get("receitaId").asLong()).isEqualTo(a);
		assertThat(primeira.get("valorOriginal").decimalValue()).isEqualByComparingTo("60.00");
		assertThat(primeira.get("valorJaEstornado").decimalValue()).isEqualByComparingTo("25.00");
		assertThat(primeira.get("valorRestanteEstornavel").decimalValue()).isEqualByComparingTo("35.00");
		assertThat(primeira.get("formaPagamentoOriginal").asString()).isEqualTo("PIX");
		assertThat(primeira.get("dataPagamentoOriginal").asString()).isEqualTo(hoje());
		assertThat(enviar(HttpMethod.GET, uri, tokenBia, null, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.GET, "/api/agendamentos/" + Long.MAX_VALUE + "/receitas-estornaveis", tokenAna,
				null, null).status()).isEqualTo(404);
	}

	@Test
	void cancelaAgendamentoComEstornosDeFormaAtomicaEIdempotente() {
		Long receita = receitaPaga("100.00");
		Long pendente = criar("/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"Pendente","valor":20,"dataVencimento":"%s",
				 "agendamentoId":%d}""".formatted(receitaAna, LocalDate.now(FUSO).plusDays(3), agendamentoAna));
		String corpo = """
				{"motivo":"Cliente desistiu","estornos":[
				  {"receitaId":%1$d,"valorEstorno":40.00,"dataPagamentoEstorno":"%2$s","formaPagamentoEstorno":"DINHEIRO"},
				  {"receitaId":%1$d,"valorEstorno":60.00,"dataPagamentoEstorno":"%2$s","formaPagamentoEstorno":"PIX"}]}"""
				.formatted(receita, hoje());
		String uri = "/api/agendamentos/" + agendamentoAna + "/cancelamento";
		String chave = chave();

		Resposta r = enviar(HttpMethod.POST, uri, tokenAna, corpo, chave);
		Resposta repetida = enviar(HttpMethod.POST, uri, tokenAna, corpo, chave);

		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("agendamento").get("status").asString()).isEqualTo("CANCELADO");
		assertThat(r.json().get("estornos")).hasSize(2);
		assertThat(r.json().get("estornos").get(0).get("receitaId").asLong()).isEqualTo(receita);
		assertThat(r.json().get("estornos").get(1).get("formaPagamentoEstorno").asString()).isEqualTo("PIX");
		assertThat(r.json().get("receitasPendentesCanceladas").get(0).asLong()).isEqualTo(pendente);
		assertThat(repetida.status()).isEqualTo(200);
		assertThat(repetida.json().get("estornos")).isEqualTo(r.json().get("estornos"));
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM agendamento_status_historico WHERE agendamento_id = " + agendamentoAna))
				.isEqualTo(2);

		assertThat(enviar(HttpMethod.POST, uri, tokenAna, corpo.replace("40.00", "41.00"), chave).status())
				.isEqualTo(409);
		// Um novo cancelamento (outra chave) do agendamento já cancelado é transição inválida
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, corpo, chave()).status()).isEqualTo(409);
	}

	@Test
	void cancelamentoComEstornosInsuficientesRetorna409ENadaMuda() {
		Long receita = receitaPaga("100.00");
		String uri = "/api/agendamentos/" + agendamentoAna + "/cancelamento";
		String parcial = """
				{"estornos":[{"receitaId":%d,"valorEstorno":99.00,"dataPagamentoEstorno":"%s",
				  "formaPagamentoEstorno":"DINHEIRO"}]}""".formatted(receita, hoje());

		assertThat(enviar(HttpMethod.POST, uri, tokenAna, parcial, chave()).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, null, chave()).status()).isEqualTo(409);

		assertThat(statusDoAgendamento()).isEqualTo("AGENDADO");
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isZero();
		assertThat(contar("SELECT count(*) FROM operacao_idempotente")).isZero();
	}

	@Test
	void cancelamentoSemCorpoSemReceitasEOpcionalDeMotivoERejeitaDadosInvalidos() {
		Long receita = receitaPaga("100.00");
		String uri = "/api/agendamentos/" + agendamentoAna + "/cancelamento";
		String futura = """
				{"estornos":[{"receitaId":%d,"valorEstorno":100.00,"dataPagamentoEstorno":"%s",
				  "formaPagamentoEstorno":"DINHEIRO"}]}""".formatted(receita, LocalDate.now(FUSO).plusDays(2));

		assertThat(enviar(HttpMethod.POST, uri, tokenAna, "{\"estornos\":[{}]}", chave()).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, uri, tokenAna, futura, chave()).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, uri, tokenBia, "{}", chave()).status()).isEqualTo(404);
		assertThat(statusDoAgendamento()).isEqualTo("AGENDADO");

		Long outro = outroAgendamento();
		Resposta r = enviar(HttpMethod.POST, "/api/agendamentos/" + outro + "/cancelamento", tokenAna, null, chave());
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("estornos")).isEmpty();
		assertThat(r.json().get("agendamento").get("status").asString()).isEqualTo("CANCELADO");
	}

	@Test
	void agendamentoConcluidoNaoPodeSerCanceladoERotaDeStatusSegueAsMesmasRegras() {
		Long receita = receitaPaga("100.00");
		String base = "/api/agendamentos/" + agendamentoAna;
		assertThat(enviar(HttpMethod.PATCH, base + "/status", tokenAna, "{\"status\":\"CONFIRMADO\"}", null).status())
				.isEqualTo(200);
		// Pela rota de status não há estornos: com valor recebido, o cancelamento é recusado
		assertThat(enviar(HttpMethod.PATCH, base + "/status", tokenAna, "{\"status\":\"CANCELADO\"}", chave()).status())
				.isEqualTo(409);
		assertThat(enviar(HttpMethod.PATCH, base + "/status", tokenAna, "{\"status\":\"CONCLUIDO\"}", null).status())
				.isEqualTo(200);

		String corpo = """
				{"estornos":[{"receitaId":%d,"valorEstorno":100.00,"dataPagamentoEstorno":"%s",
				  "formaPagamentoEstorno":"DINHEIRO"}]}""".formatted(receita, hoje());
		assertThat(enviar(HttpMethod.POST, base + "/cancelamento", tokenAna, corpo, chave()).status()).isEqualTo(409);
		assertThat(statusDoAgendamento()).isEqualTo("CONCLUIDO");
		assertThat(contar("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'")).isZero();
	}

	@Test
	void cancelamentoSemEstornosExigeChaveValidaEEhIdempotentePelasDuasRotas() {
		Long pendente = criar("/api/lancamentos", tokenAna, """
				{"tipo":"RECEITA","categoriaId":%d,"descricao":"Pendente","valor":20,"dataVencimento":"%s",
				 "agendamentoId":%d}""".formatted(receitaAna, LocalDate.now(FUSO).plusDays(3), agendamentoAna));
		String post = "/api/agendamentos/" + agendamentoAna + "/cancelamento";
		String patch = "/api/agendamentos/" + agendamentoAna + "/status";
		String corpoPatch = "{\"status\":\"CANCELADO\",\"motivo\":\"Desistiu\"}";
		String historicoAgendaSql = "SELECT count(*) FROM agendamento_status_historico WHERE agendamento_id = "
				+ agendamentoAna;

		// Sem chave ou com chave inválida: 400 e nada muda, em ambas as rotas
		for (String invalida : new String[] { null, "", "nao-e-uuid" }) {
			assertThat(enviar(HttpMethod.POST, post, tokenAna, "{\"motivo\":\"Desistiu\"}", invalida).status())
					.as("POST " + invalida).isEqualTo(400);
			assertThat(enviar(HttpMethod.PATCH, patch, tokenAna, corpoPatch, invalida).status())
					.as("PATCH " + invalida).isEqualTo(400);
		}
		assertThat(statusDoAgendamento()).isEqualTo("AGENDADO");
		assertThat(contar("SELECT count(*) FROM operacao_idempotente")).isZero();
		assertThat(contar(historicoAgendaSql)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT status FROM lancamento_financeiro WHERE id = ?", String.class,
				pendente)).isEqualTo("PENDENTE");

		String chave = chave();
		Resposta primeira = enviar(HttpMethod.POST, post, tokenAna, "{\"motivo\":\"Desistiu\"}", chave);
		assertThat(primeira.status()).as(primeira.corpo()).isEqualTo(200);
		long historico = contar("SELECT count(*) FROM lancamento_status_historico");
		long historicoAgenda = contar(historicoAgendaSql);

		Resposta repetida = enviar(HttpMethod.POST, post, tokenAna, "{\"motivo\":\"Desistiu\"}", chave);
		Resposta repetidaPelaRotaLegada = enviar(HttpMethod.PATCH, patch, tokenAna, corpoPatch, chave);

		assertThat(repetida.status()).isEqualTo(200);
		assertThat(repetida.json().get("receitasPendentesCanceladas"))
				.isEqualTo(primeira.json().get("receitasPendentesCanceladas"));
		assertThat(repetidaPelaRotaLegada.status()).isEqualTo(200);
		assertThat(contar("SELECT count(*) FROM lancamento_status_historico")).isEqualTo(historico);
		assertThat(contar(historicoAgendaSql)).isEqualTo(historicoAgenda);

		// Mesma chave com motivo diferente ou para outro agendamento: 409
		assertThat(enviar(HttpMethod.POST, post, tokenAna, "{\"motivo\":\"Outro\"}", chave).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.PATCH, patch, tokenAna, "{\"status\":\"CANCELADO\",\"motivo\":\"Outro\"}",
				chave).status()).isEqualTo(409);
		Long outro = outroAgendamento();
		assertThat(enviar(HttpMethod.POST, "/api/agendamentos/" + outro + "/cancelamento", tokenAna,
				"{\"motivo\":\"Desistiu\"}", chave).status()).isEqualTo(409);
		assertThat(jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, outro))
				.isEqualTo("AGENDADO");
	}

	private Long outroAgendamento() {
		Long servico = jdbc.queryForObject("SELECT id FROM servico LIMIT 1", Long.class);
		String inicio = LocalDate.now(FUSO).plusDays(31).atTime(10, 0).atZone(FUSO).toOffsetDateTime()
				.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
		return criar("/api/agendamentos", tokenAna,
				"{\"clienteId\":%d,\"dataHoraInicio\":\"%s\",\"servicoIds\":[%d]}".formatted(clienteAna, inicio, servico));
	}
}
