package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.StreamSupport;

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
class AgendamentoControllerIT {

	private static final String URL = "/api/agendamentos";
	private static final String SENHA = "SenhaSegura123";

	private record Resposta(int status, String corpo, JsonMapper mapper) {

		JsonNode json() {
			return mapper.readTree(corpo);
		}

		List<Long> ids() {
			return StreamSupport.stream(json().spliterator(), false).map(n -> n.get("id").asLong()).toList();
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
	private Long idAna;
	private Long clienteAna;
	private Long clienteBia;
	private Long servicoAna; // 60 min, 100.00
	private Long servicoAna2; // 30 min, 50.50
	private Long servicoBia;

	@BeforeEach
	void prepararDados() {
		limpar();
		idAna = cadastrarUsuaria("ana@exemplo.com");
		cadastrarUsuaria("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
		clienteAna = criarCliente(tokenAna, "Carla");
		clienteBia = criarCliente(tokenBia, "Elisa");
		servicoAna = criarServico(tokenAna, "Limpeza", "100.00", 60);
		servicoAna2 = criarServico(tokenAna, "Massagem", "50.50", 30);
		servicoBia = criarServico(tokenBia, "Hora", "10.00", 60);
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM operacao_idempotente");
		jdbc.update("DELETE FROM agendamento_status_historico");
		jdbc.update("DELETE FROM agendamento_servico");
		jdbc.update("DELETE FROM agendamento");
		jdbc.update("DELETE FROM servico");
		jdbc.update("DELETE FROM anamnese_resposta");
		jdbc.update("DELETE FROM anamnese");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	// ---------- Infraestrutura ----------

	private Long cadastrarUsuaria(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/usuarios")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":\"Usuária\",\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange()
				.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(201);
		return jsonMapper.readTree(result.getResponseBody()).get("id").asLong();
	}

	private String login(String email) {
		EntityExchangeResult<String> result = client.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"email\":\"%s\",\"senha\":\"%s\"}".formatted(email, SENHA))
				.exchange()
				.returnResult(String.class);
		assertThat(result.getStatus().value()).isEqualTo(200);
		return jsonMapper.readTree(result.getResponseBody()).get("accessToken").asString();
	}

	private Resposta enviar(HttpMethod metodo, String uri, String token, String corpo) {
		RestTestClient.RequestBodySpec spec = client.method(metodo).uri(uri);
		if (token != null) {
			spec = spec.header("Authorization", "Bearer " + token);
		}
		// O cancelamento exige Idempotency-Key também pela rota de status
		if (metodo == HttpMethod.PATCH && corpo != null && corpo.contains("\"CANCELADO\"")) {
			spec = spec.header("Idempotency-Key", java.util.UUID.randomUUID().toString());
		}
		if (corpo != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON);
			spec.body(corpo);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
		return new Resposta(result.getStatus().value(), result.getResponseBody(), jsonMapper);
	}

	private Long criarCliente(String token, String nome) {
		Resposta r = enviar(HttpMethod.POST, "/api/clientes", token,
				"{\"nome\":\"%s\",\"telefone\":\"11999990000\"}".formatted(nome));
		assertThat(r.status()).isEqualTo(201);
		return r.json().get("id").asLong();
	}

	private Long criarServico(String token, String nome, String preco, int minutos) {
		Resposta r = enviar(HttpMethod.POST, "/api/servicos", token,
				"{\"nome\":\"%s\",\"preco\":%s,\"duracaoMinutos\":%d}".formatted(nome, preco, minutos));
		assertThat(r.status()).isEqualTo(201);
		return r.json().get("id").asLong();
	}

	/** ISO-8601 com offset de America/Sao_Paulo, {@code dias} à frente de hoje. */
	private static String quando(int dias, int hora, int minuto) {
		return LocalDate.now(HorarioComercial.FUSO).plusDays(dias).atTime(hora, minuto)
				.atZone(HorarioComercial.FUSO).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	private static String corpo(Long cliente, String inicio, String servicos, String observacoes) {
		return """
				{"clienteId":%d,"dataHoraInicio":"%s","servicoIds":%s%s}
				""".formatted(cliente, inicio, servicos,
				observacoes == null ? "" : ",\"observacoes\":\"" + observacoes + "\"");
	}

	private Long criarAgendamento(String token, Long cliente, String inicio, Long... servicos) {
		String ids = java.util.Arrays.toString(servicos);
		Resposta r = enviar(HttpMethod.POST, URL, token, corpo(cliente, inicio, ids, null));
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		return r.json().get("id").asLong();
	}

	private Resposta alterarStatus(String token, Long id, String corpo) {
		return enviar(HttpMethod.PATCH, URL + "/" + id + "/status", token, corpo);
	}

	private String statusNoBanco(Long id) {
		return jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, id);
	}

	private long contar(String tabela) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Long.class);
	}

	// ---------- Autenticação ----------

	@Test
	void requisicoesSemTokenOuComTokenInvalidoRetornam401() {
		Long id = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		String valido = corpo(clienteAna, quando(31, 10, 0), "[" + servicoAna + "]", null);

		for (String token : new String[] { null, "token.invalido.xyz" }) {
			assertThat(enviar(HttpMethod.POST, URL, token, valido).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + clienteAna, token, null).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.GET, URL + "/" + id, token, null).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PUT, URL + "/" + id, token, valido).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/status", token, "{\"status\":\"CONFIRMADO\"}")
					.status()).isEqualTo(401);
		}
		assertThat(statusNoBanco(id)).isEqualTo("AGENDADO");
		assertThat(contar("agendamento")).isEqualTo(1);
	}

	// ---------- Criação ----------

	@Test
	void criaAgendamentoERetorna201ComEstruturaCompleta() {
		String corpo = corpo(clienteAna, quando(30, 10, 0), "[%d,%d]".formatted(servicoAna, servicoAna2),
				"Primeira visita");

		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(201);
		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isPositive();
		assertThat(json.get("clienteId").asLong()).isEqualTo(clienteAna);
		assertThat(json.get("clienteNome").asString()).isEqualTo("Carla");
		assertThat(json.get("status").asString()).isEqualTo("AGENDADO");
		assertThat(json.get("observacoes").asString()).isEqualTo("Primeira visita");
		assertThat(json.get("precoTotal").decimalValue()).isEqualByComparingTo("150.50");
		assertThat(json.get("duracaoTotalMinutos").asInt()).isEqualTo(90);
		assertThat(json.get("foraDoHorarioComercial").asBoolean()).isFalse();
		assertThat(json.get("dataCancelamento").isNull()).isTrue();
		assertThat(json.get("dataCriacao").isNull()).isFalse();
		assertThat(json.get("dataAtualizacao").isNull()).isFalse();
		JsonNode servicos = json.get("servicos");
		assertThat(servicos).hasSize(2);
		assertThat(servicos.get(0).get("servicoId").asLong()).isEqualTo(servicoAna);
		assertThat(servicos.get(0).get("nome").asString()).isEqualTo("Limpeza");
		assertThat(servicos.get(0).get("precoAplicado").decimalValue()).isEqualByComparingTo("100.00");
		assertThat(servicos.get(0).get("duracaoAplicada").asInt()).isEqualTo(60);
		assertThat(resposta.corpo()).doesNotContain("usuario");

		// ISO-8601 com offset de America/Sao_Paulo
		assertThat(json.get("dataHoraInicio").asString()).isEqualTo(quando(30, 10, 0));
		assertThat(json.get("dataHoraFim").asString()).isEqualTo(quando(30, 11, 30));
		assertThat(OffsetDateTime.parse(json.get("dataHoraInicio").asString()).getOffset().getTotalSeconds())
				.isEqualTo(-3 * 3600);
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM agendamento WHERE id = ?", Long.class,
				json.get("id").asLong())).isEqualTo(idAna);
	}

	@Test
	void aceitaInstanteEmUtcEResponderNoFusoDeNegocio() {
		// 13:00Z equivale a 10:00 em America/Sao_Paulo
		String utc = OffsetDateTime.parse(quando(30, 10, 0)).withOffsetSameInstant(java.time.ZoneOffset.UTC)
				.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, utc, "[" + servicoAna + "]", null));

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.json().get("dataHoraInicio").asString()).isEqualTo(quando(30, 10, 0));
	}

	@Test
	void ignoraUsuarioIdEStatusEnviadosNoCorpo() {
		String corpo = """
				{"clienteId":%d,"dataHoraInicio":"%s","servicoIds":[%d],"usuarioId":%d,"status":"CONCLUIDO"}
				""".formatted(clienteAna, quando(30, 10, 0), servicoAna, clienteBia);

		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.json().get("status").asString()).isEqualTo("AGENDADO");
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM agendamento", Long.class)).isEqualTo(idAna);
	}

	@Test
	void avisaQuandoForaDoHorarioComercialSemRejeitar() {
		Resposta cedo = enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(30, 6, 0), "[" + servicoAna + "]", null));
		Resposta tarde = enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(31, 21, 30), "[" + servicoAna + "]", null));
		Resposta dentro = enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(32, 9, 0), "[" + servicoAna + "]", null));

		assertThat(cedo.status()).isEqualTo(201);
		assertThat(cedo.json().get("foraDoHorarioComercial").asBoolean()).isTrue();
		assertThat(tarde.status()).isEqualTo(201);
		assertThat(tarde.json().get("foraDoHorarioComercial").asBoolean()).isTrue();
		assertThat(dentro.json().get("foraDoHorarioComercial").asBoolean()).isFalse();

		Long id = cedo.json().get("id").asLong();
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).json().get("foraDoHorarioComercial")
				.asBoolean()).isTrue();
	}

	@Test
	void validacaoRetorna400ComErrosPorCampoEmPortugues() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, "{}");

		assertThat(resposta.status()).isEqualTo(400);
		JsonNode erros = resposta.json().get("errors");
		List<String> campos = StreamSupport.stream(erros.spliterator(), false)
				.map(e -> e.get("field").asString()).toList();
		assertThat(campos).containsExactlyInAnyOrder("clienteId", "dataHoraInicio", "servicoIds");
		assertThat(resposta.corpo()).contains("A cliente é obrigatória", "Informe ao menos um serviço",
				"A data e a hora de início são obrigatórias");
		assertThat(resposta.json().get("status").asInt()).isEqualTo(400);
		assertThat(resposta.json().get("path").asString()).isEqualTo(URL);
	}

	@Test
	void rejeitaCorposInvalidosComStatus400SemGravarNada() {
		String inicio = quando(30, 10, 0);
		String[] invalidos = {
				corpo(clienteAna, inicio, "[]", null),
				"{\"clienteId\":%d,\"dataHoraInicio\":\"%s\"}".formatted(clienteAna, inicio),
				corpo(clienteAna, inicio, "[null]", null),
				corpo(clienteAna, inicio, "[%d,%d]".formatted(servicoAna, servicoAna), null), // repetidos
				corpo(clienteAna, inicio, "[\"x\"]", null),
				// sem offset de fuso
				"{\"clienteId\":%d,\"dataHoraInicio\":\"2099-01-01T10:00:00\",\"servicoIds\":[%d]}"
						.formatted(clienteAna, servicoAna),
				corpo(clienteAna, "nao-e-data", "[" + servicoAna + "]", null),
				corpo(clienteAna, quando(-1, 10, 0), "[" + servicoAna + "]", null), // passado
				"{malformado" };

		for (String invalido : invalidos) {
			assertThat(enviar(HttpMethod.POST, URL, tokenAna, invalido).status()).as(invalido).isEqualTo(400);
		}
		assertThat(contar("agendamento")).isZero();
	}

	@Test
	void servicoInativoRetorna400EOutrosConflitosRetornam404Ou409() {
		Long inativo = criarServico(tokenAna, "Inativo", "10.00", 30);
		assertThat(enviar(HttpMethod.PATCH, "/api/servicos/" + inativo + "/ativacao", tokenAna, "{\"ativo\":false}")
				.status()).isEqualTo(200);
		criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);

		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(31, 10, 0), "[" + inativo + "]", null)).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(30, 10, 30), "[" + servicoAna + "]", null)).status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				corpo(clienteAna, quando(31, 10, 0), "[999999]", null)).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				corpo(999999L, quando(31, 10, 0), "[" + servicoAna + "]", null)).status()).isEqualTo(404);
		assertThat(contar("agendamento")).isEqualTo(1);
	}

	// ---------- Consulta e listagem ----------

	@Test
	void buscaPorIdRetornaOAgendamento() {
		Long id = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna, servicoAna2);

		Resposta resposta = enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().get("id").asLong()).isEqualTo(id);
		assertThat(resposta.json().get("servicos")).hasSize(2);
		assertThat(resposta.json().get("duracaoTotalMinutos").asInt()).isEqualTo(90);
		assertThat(enviar(HttpMethod.GET, URL + "/999999", tokenAna, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.GET, URL + "/abc", tokenAna, null).status()).isEqualTo(400);
	}

	@Test
	void listaPorPeriodoSemiabertoEmOrdemDeInicio() {
		Long tarde = criarAgendamento(tokenAna, clienteAna, quando(30, 14, 0), servicoAna);
		Long cedo = criarAgendamento(tokenAna, clienteAna, quando(30, 9, 0), servicoAna);
		criarAgendamento(tokenAna, clienteAna, quando(31, 9, 0), servicoAna); // fim exclusivo
		criarAgendamento(tokenAna, clienteAna, quando(29, 9, 0), servicoAna);

		Resposta resposta = enviar(HttpMethod.GET,
				URL + "?inicio=" + quando(30, 0, 0) + "&fim=" + quando(31, 9, 0), tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.ids()).containsExactly(cedo, tarde);
		assertThat(resposta.json().get(0).get("servicos")).hasSize(1);
		assertThat(enviar(HttpMethod.GET, URL + "?inicio=" + quando(60, 0, 0) + "&fim=" + quando(61, 0, 0), tokenAna,
				null).corpo()).isEqualTo("[]");
	}

	@Test
	void listaPorCliente() {
		Long outraCliente = criarCliente(tokenAna, "Débora");
		Long deCarla = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		Long deDebora = criarAgendamento(tokenAna, outraCliente, quando(30, 12, 0), servicoAna);

		assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + clienteAna, tokenAna, null).ids())
				.containsExactly(deCarla);
		assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + outraCliente, tokenAna, null).ids())
				.containsExactly(deDebora);
		assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + clienteBia, tokenAna, null).status()).isEqualTo(404);
	}

	@Test
	void filtrosAusentesIncompletosOuCombinadosRetornam400() {
		String inicio = quando(30, 0, 0);
		String fim = quando(31, 0, 0);

		assertThat(enviar(HttpMethod.GET, URL, tokenAna, null).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, URL + "?inicio=" + inicio, tokenAna, null).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, URL + "?fim=" + fim, tokenAna, null).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + clienteAna + "&inicio=" + inicio + "&fim=" + fim,
				tokenAna, null).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, URL + "?inicio=" + fim + "&fim=" + inicio, tokenAna, null).status())
				.isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, URL + "?inicio=ontem&fim=" + fim, tokenAna, null).status())
				.isEqualTo(400);
	}

	// ---------- Atualização ----------

	@Test
	void atualizaClienteHorarioServicosEObservacoesPreservandoStatus() {
		Long outraCliente = criarCliente(tokenAna, "Débora");
		Long id = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		assertThat(alterarStatus(tokenAna, id, "{\"status\":\"CONFIRMADO\"}").status()).isEqualTo(200);

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				corpo(outraCliente, quando(31, 15, 0), "[" + servicoAna2 + "]", "Atualizado"));

		assertThat(resposta.status()).isEqualTo(200);
		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isEqualTo(id);
		assertThat(json.get("status").asString()).isEqualTo("CONFIRMADO");
		assertThat(json.get("clienteId").asLong()).isEqualTo(outraCliente);
		assertThat(json.get("dataHoraInicio").asString()).isEqualTo(quando(31, 15, 0));
		assertThat(json.get("dataHoraFim").asString()).isEqualTo(quando(31, 15, 30));
		assertThat(json.get("precoTotal").decimalValue()).isEqualByComparingTo("50.50");
		assertThat(json.get("duracaoTotalMinutos").asInt()).isEqualTo(30);
		assertThat(json.get("observacoes").asString()).isEqualTo("Atualizado");
		assertThat(json.get("servicos")).hasSize(1);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).json().get("clienteId").asLong())
				.isEqualTo(outraCliente);
	}

	@Test
	void atualizacaoValidaRejeitaConflitoNaoEditavelEDadosInvalidos() {
		Long primeiro = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		Long segundo = criarAgendamento(tokenAna, clienteAna, quando(30, 12, 0), servicoAna);
		Long cancelado = criarAgendamento(tokenAna, clienteAna, quando(31, 10, 0), servicoAna);
		assertThat(alterarStatus(tokenAna, cancelado, "{\"status\":\"CANCELADO\"}").status()).isEqualTo(200);

		// sobreposição com o primeiro
		assertThat(enviar(HttpMethod.PUT, URL + "/" + segundo, tokenAna,
				corpo(clienteAna, quando(30, 10, 30), "[" + servicoAna + "]", null)).status()).isEqualTo(409);
		// cancelado não pode ser editado
		assertThat(enviar(HttpMethod.PUT, URL + "/" + cancelado, tokenAna,
				corpo(clienteAna, quando(32, 10, 0), "[" + servicoAna + "]", null)).status()).isEqualTo(409);
		// corpo inválido e id inexistente
		assertThat(enviar(HttpMethod.PUT, URL + "/" + primeiro, tokenAna, "{}").status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.PUT, URL + "/999999", tokenAna,
				corpo(clienteAna, quando(32, 10, 0), "[" + servicoAna + "]", null)).status()).isEqualTo(404);

		assertThat(enviar(HttpMethod.GET, URL + "/" + segundo, tokenAna, null).json().get("dataHoraInicio")
				.asString()).isEqualTo(quando(30, 12, 0));
	}

	// ---------- Status ----------

	@Test
	void realizaTransicoesValidasERegistraHistoricoEMotivoDeCancelamento() {
		Long confirmado = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		Long cancelado = criarAgendamento(tokenAna, clienteAna, quando(31, 10, 0), servicoAna);
		Long semMotivo = criarAgendamento(tokenAna, clienteAna, quando(32, 10, 0), servicoAna);

		Resposta confirmacao = alterarStatus(tokenAna, confirmado, "{\"status\":\"CONFIRMADO\"}");
		assertThat(confirmacao.status()).isEqualTo(200);
		assertThat(confirmacao.json().get("status").asString()).isEqualTo("CONFIRMADO");
		Resposta conclusao = alterarStatus(tokenAna, confirmado, "{\"status\":\"CONCLUIDO\"}");
		assertThat(conclusao.status()).isEqualTo(200);
		assertThat(conclusao.json().get("status").asString()).isEqualTo("CONCLUIDO");

		Resposta cancelamento = alterarStatus(tokenAna, cancelado,
				"{\"status\":\"CANCELADO\",\"motivo\":\"Cliente desistiu\"}");
		assertThat(cancelamento.status()).isEqualTo(200);
		assertThat(cancelamento.json().get("status").asString()).isEqualTo("CANCELADO");
		assertThat(cancelamento.json().get("dataCancelamento").asString()).endsWith("-03:00");
		assertThat(alterarStatus(tokenAna, semMotivo, "{\"status\":\"CANCELADO\"}").status()).isEqualTo(200);

		assertThat(jdbc.queryForList("""
				SELECT status_anterior, status_novo FROM agendamento_status_historico
				WHERE agendamento_id = ? ORDER BY id
				""", confirmado)).hasSize(3);
		assertThat(jdbc.queryForObject("""
				SELECT motivo FROM agendamento_status_historico WHERE agendamento_id = ? AND status_novo = 'CANCELADO'
				""", String.class, cancelado)).isEqualTo("Cliente desistiu");
		assertThat(jdbc.queryForObject("""
				SELECT motivo FROM agendamento_status_historico WHERE agendamento_id = ? AND status_novo = 'CANCELADO'
				""", String.class, semMotivo)).isNull();
		assertThat(contar("agendamento")).isEqualTo(3); // nada é excluído
	}

	@Test
	void transicoesInvalidasRetornam409SemAlterarOStatus() {
		Long agendado = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		Long concluido = criarAgendamento(tokenAna, clienteAna, quando(31, 10, 0), servicoAna);
		alterarStatus(tokenAna, concluido, "{\"status\":\"CONFIRMADO\"}");
		alterarStatus(tokenAna, concluido, "{\"status\":\"CONCLUIDO\"}");
		Long cancelado = criarAgendamento(tokenAna, clienteAna, quando(32, 10, 0), servicoAna);
		alterarStatus(tokenAna, cancelado, "{\"status\":\"CANCELADO\"}");

		// AGENDADO -> CONCLUIDO e AGENDADO -> AGENDADO
		assertThat(alterarStatus(tokenAna, agendado, "{\"status\":\"CONCLUIDO\"}").status()).isEqualTo(409);
		Resposta paraAgendado = alterarStatus(tokenAna, agendado, "{\"status\":\"AGENDADO\"}");
		assertThat(paraAgendado.status()).isEqualTo(409);
		assertThat(paraAgendado.json().get("message").asString()).contains("AGENDADO");
		// estados finais não mudam mais; repetição também é inválida
		for (String destino : List.of("CONFIRMADO", "CONCLUIDO", "CANCELADO", "AGENDADO")) {
			assertThat(alterarStatus(tokenAna, concluido, "{\"status\":\"%s\"}".formatted(destino)).status())
					.as("CONCLUIDO -> " + destino).isEqualTo(409);
			assertThat(alterarStatus(tokenAna, cancelado, "{\"status\":\"%s\"}".formatted(destino)).status())
					.as("CANCELADO -> " + destino).isEqualTo(409);
		}
		alterarStatus(tokenAna, agendado, "{\"status\":\"CONFIRMADO\"}");
		assertThat(alterarStatus(tokenAna, agendado, "{\"status\":\"CONFIRMADO\"}").status()).isEqualTo(409);

		assertThat(statusNoBanco(agendado)).isEqualTo("CONFIRMADO");
		assertThat(statusNoBanco(concluido)).isEqualTo("CONCLUIDO");
		assertThat(statusNoBanco(cancelado)).isEqualTo("CANCELADO");
	}

	@Test
	void corpoDeStatusInvalidoRetorna400() {
		Long id = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);

		assertThat(alterarStatus(tokenAna, id, "{}").status()).isEqualTo(400);
		assertThat(alterarStatus(tokenAna, id, "{\"status\":null}").status()).isEqualTo(400);
		assertThat(alterarStatus(tokenAna, id, "{\"status\":\"INEXISTENTE\"}").status()).isEqualTo(400);
		assertThat(alterarStatus(tokenAna, id, "{\"status\":\"confirmado\"}").status()).isEqualTo(400);
		// o motivo só faz sentido no cancelamento
		Resposta motivoIndevido = alterarStatus(tokenAna, id, "{\"status\":\"CONFIRMADO\",\"motivo\":\"x\"}");
		assertThat(motivoIndevido.status()).isEqualTo(400);
		assertThat(motivoIndevido.json().get("message").asString()).contains("motivo");
		assertThat(statusNoBanco(id)).isEqualTo("AGENDADO");
	}

	// ---------- Isolamento entre usuárias ----------

	@Test
	void agendamentoDeOutraUsuariaRetorna404EPermaneceIntacto() {
		Long id = criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);
		String corpoBia = corpo(clienteBia, quando(31, 10, 0), "[" + servicoBia + "]", null);

		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenBia, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenBia, corpoBia).status()).isEqualTo(404);
		for (String destino : List.of("CONFIRMADO", "CONCLUIDO", "CANCELADO", "AGENDADO")) {
			assertThat(alterarStatus(tokenBia, id, "{\"status\":\"%s\"}".formatted(destino)).status())
					.as(destino).isEqualTo(404);
		}
		// mesma resposta de um id que não existe
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenBia, null).json().get("message").asString())
				.isEqualTo(enviar(HttpMethod.GET, URL + "/999999", tokenBia, null).json().get("message").asString());

		// listagens e recursos relacionados da Ana também são invisíveis para a Bia
		assertThat(enviar(HttpMethod.GET, URL + "?clienteId=" + clienteAna, tokenBia, null).status())
				.isEqualTo(404);
		assertThat(enviar(HttpMethod.GET, URL + "?inicio=" + quando(0, 0, 0) + "&fim=" + quando(90, 0, 0), tokenBia,
				null).corpo()).isEqualTo("[]");
		assertThat(enviar(HttpMethod.POST, URL, tokenBia,
				corpo(clienteAna, quando(40, 10, 0), "[" + servicoBia + "]", null)).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.POST, URL, tokenBia,
				corpo(clienteBia, quando(40, 10, 0), "[" + servicoAna + "]", null)).status()).isEqualTo(404);

		assertThat(statusNoBanco(id)).isEqualTo("AGENDADO");
		assertThat(contar("agendamento_status_historico")).isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).json().get("dataHoraInicio").asString())
				.isEqualTo(quando(30, 10, 0));
	}

	@Test
	void usuariasDiferentesPodemOcuparOMesmoHorario() {
		criarAgendamento(tokenAna, clienteAna, quando(30, 10, 0), servicoAna);

		Resposta deBia = enviar(HttpMethod.POST, URL, tokenBia,
				corpo(clienteBia, quando(30, 10, 0), "[" + servicoBia + "]", null));

		assertThat(deBia.status()).isEqualTo(201);
	}
}
