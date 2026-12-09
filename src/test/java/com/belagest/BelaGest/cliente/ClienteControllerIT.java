package com.belagest.BelaGest.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.belagest.BelaGest.config.JwtProperties;
import com.belagest.BelaGest.support.JwtTestTokens;
import com.belagest.BelaGest.support.PostgresTestConfig;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class ClienteControllerIT {

	private static final String URL = "/api/clientes";
	private static final String SENHA = "SenhaSegura123";
	private static final String OUTRO_SEGREDO = "outro-segredo-ficticio-com-mais-de-32-bytes-ok";

	private static final String CORPO_VALIDO = """
			{"nome":"Carla","telefone":"11988887777","email":"carla@exemplo.com",
			"dataNascimento":"1990-05-20","observacoes":"Alergia a amônia"}
			""";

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

	@Autowired
	private JwtProperties jwtProperties;

	private String tokenAna;
	private String tokenBia;
	private Long idAna;
	private Long idBia;

	// Outros ITs executam "DELETE FROM usuario"; os clientes precisam sair antes (FK)
	@BeforeEach
	void prepararUsuarias() {
		limpar();
		idAna = cadastrarUsuaria("ana@exemplo.com");
		idBia = cadastrarUsuaria("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM anamnese_resposta");
		jdbc.update("DELETE FROM anamnese");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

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
		if (corpo != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON);
			spec.body(corpo);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
		return new Resposta(result.getStatus().value(), result.getResponseBody(), jsonMapper);
	}

	private Long criarCliente(String token, String nome) {
		Resposta resposta = enviar(HttpMethod.POST, URL, token,
				"{\"nome\":\"%s\",\"telefone\":\"11999990000\"}".formatted(nome));
		assertThat(resposta.status()).isEqualTo(201);
		return resposta.json().get("id").asLong();
	}

	private long contarClientes() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM cliente", Long.class);
	}

	private void verificarErro(Resposta resposta, int status, String path) {
		assertThat(resposta.status()).isEqualTo(status);
		JsonNode json = resposta.json();
		assertThat(json.get("status").asInt()).isEqualTo(status);
		assertThat(json.get("path").asString()).isEqualTo(path);
		assertThat(json.has("message")).isTrue();
	}

	// ---------- Cadastro ----------

	@Test
	void cadastraClienteRetorna201ComDadosEVinculaAUsuariaDoToken() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, CORPO_VALIDO);

		assertThat(resposta.status()).isEqualTo(201);
		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isPositive();
		assertThat(json.get("nome").asString()).isEqualTo("Carla");
		assertThat(json.get("telefone").asString()).isEqualTo("11988887777");
		assertThat(json.get("email").asString()).isEqualTo("carla@exemplo.com");
		assertThat(json.get("dataNascimento").asString()).isEqualTo("1990-05-20");
		assertThat(json.get("observacoes").asString()).isEqualTo("Alergia a amônia");
		assertThat(json.has("dataCriacao")).isTrue();
		assertThat(json.has("dataAtualizacao")).isTrue();
		assertThat(resposta.corpo()).doesNotContain("usuarioId", "usuario_id", "usuario\"");

		Long dono = jdbc.queryForObject("SELECT usuario_id FROM cliente WHERE id = ?", Long.class,
				json.get("id").asLong());
		assertThat(dono).isEqualTo(idAna);
	}

	@Test
	void cadastroAceitaApenasCamposObrigatorios() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna,
				"{\"nome\":\"Carla\",\"telefone\":\"11988887777\"}");

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.json().get("email").isNull()).isTrue();
		assertThat(resposta.json().get("dataNascimento").isNull()).isTrue();
	}

	@Test
	void cadastroIgnoraIdEUsuarioIdEnviadosNoCorpo() {
		String corpo = "{\"id\":999,\"usuarioId\":%d,\"usuario_id\":%d,\"nome\":\"Carla\",\"telefone\":\"1\"}"
				.formatted(idBia, idBia);

		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(201);
		long id = resposta.json().get("id").asLong();
		assertThat(id).isNotEqualTo(999L);
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM cliente WHERE id = ?", Long.class, id))
				.isEqualTo(idAna);
	}

	// ---------- Listagem ----------

	@Test
	void listaApenasClientesDaUsuariaAutenticada() {
		criarCliente(tokenAna, "Cliente 1 da Ana");
		criarCliente(tokenAna, "Cliente 2 da Ana");
		criarCliente(tokenBia, "Cliente da Bia");

		Resposta daAna = enviar(HttpMethod.GET, URL, tokenAna, null);
		Resposta daBia = enviar(HttpMethod.GET, URL, tokenBia, null);

		assertThat(daAna.status()).isEqualTo(200);
		assertThat(daAna.json().size()).isEqualTo(2);
		assertThat(daAna.corpo()).contains("Cliente 1 da Ana", "Cliente 2 da Ana")
				.doesNotContain("Cliente da Bia", "usuarioId");
		assertThat(daBia.status()).isEqualTo(200);
		assertThat(daBia.json().size()).isEqualTo(1);
		assertThat(daBia.json().get(0).get("nome").asString()).isEqualTo("Cliente da Bia");
	}

	@Test
	void listaVaziaRetorna200ComArrayVazio() {
		Resposta resposta = enviar(HttpMethod.GET, URL, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().isArray()).isTrue();
		assertThat(resposta.json().size()).isZero();
	}

	// ---------- Consulta ----------

	@Test
	void consultaClienteDaUsuariaRetorna200() {
		long id = resposta201(enviar(HttpMethod.POST, URL, tokenAna, CORPO_VALIDO));

		Resposta resposta = enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().get("id").asLong()).isEqualTo(id);
		assertThat(resposta.json().get("nome").asString()).isEqualTo("Carla");
		assertThat(resposta.corpo()).doesNotContain("usuarioId");
	}

	@Test
	void consultaDeClienteInexistenteRetorna404() {
		verificarErro(enviar(HttpMethod.GET, URL + "/999999", tokenAna, null), 404, URL + "/999999");
	}

	// ---------- Atualização ----------

	@Test
	void atualizaClienteRetorna200ESubstituiOsDados() {
		long id = resposta201(enviar(HttpMethod.POST, URL, tokenAna, CORPO_VALIDO));
		String antesCriacao = jdbc.queryForObject(
				"SELECT data_criacao::text FROM cliente WHERE id = ?", String.class, id);

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"nome\":\"Carla Souza\",\"telefone\":\"11900001111\"}");

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().get("id").asLong()).isEqualTo(id);
		assertThat(resposta.json().get("nome").asString()).isEqualTo("Carla Souza");
		assertThat(resposta.json().get("telefone").asString()).isEqualTo("11900001111");
		assertThat(resposta.json().get("email").isNull()).isTrue();
		assertThat(resposta.json().get("observacoes").isNull()).isTrue();
		assertThat(jdbc.queryForObject("SELECT nome FROM cliente WHERE id = ?", String.class, id))
				.isEqualTo("Carla Souza");
		assertThat(jdbc.queryForObject("SELECT data_criacao::text FROM cliente WHERE id = ?", String.class, id))
				.isEqualTo(antesCriacao);
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM cliente WHERE id = ?", Long.class, id))
				.isEqualTo(idAna);
		assertThat(jdbc.queryForObject(
				"SELECT data_atualizacao > data_criacao FROM cliente WHERE id = ?", Boolean.class, id))
				.isTrue();
	}

	@Test
	void atualizacaoNaoPermiteTrocarProprietariaPeloCorpo() {
		long id = criarCliente(tokenAna, "Carla");

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"usuarioId\":%d,\"nome\":\"Carla\",\"telefone\":\"1\"}".formatted(idBia));

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM cliente WHERE id = ?", Long.class, id))
				.isEqualTo(idAna);
	}

	@Test
	void atualizacaoDeClienteInexistenteRetorna404() {
		verificarErro(enviar(HttpMethod.PUT, URL + "/999999", tokenAna, CORPO_VALIDO), 404, URL + "/999999");
	}

	// ---------- Exclusão ----------

	@Test
	void excluiClienteRetorna204ESomeDaConsulta() {
		long id = criarCliente(tokenAna, "Carla");

		Resposta exclusao = enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null);

		assertThat(exclusao.status()).isEqualTo(204);
		assertThat(exclusao.corpo()).isNullOrEmpty();
		assertThat(contarClientes()).isZero();
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null).status()).isEqualTo(404);
	}

	@Test
	void exclusaoDeClienteComAnamneseRetorna409ESemRemoverNada() {
		long id = criarCliente(tokenAna, "Carla");
		jdbc.update("""
				INSERT INTO anamnese (cliente_id, versao, data_envio, declaracao_veracidade,
				data_confirmacao, versao_aviso_privacidade)
				VALUES (?, 1, now(), true, now(), '2026-01')""", id);
		jdbc.update("""
				INSERT INTO anamnese_resposta (anamnese_id, codigo_pergunta, pergunta, resposta)
				SELECT id, 'ALERGIA', 'Possui alergia?', 'Sim' FROM anamnese WHERE cliente_id = ?""", id);

		Resposta resposta = enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null);

		verificarErro(resposta, 409, URL + "/" + id);
		assertThat(resposta.json().get("message").asString())
				.isEqualTo("Não é possível excluir esta cliente porque ela possui registros associados.");
		assertThat(resposta.corpo()).doesNotContainIgnoringCase("anamnese", "constraint", "fk_", "SQL");
		assertThat(contarClientes()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM anamnese", Long.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM anamnese_resposta", Long.class)).isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null).status()).isEqualTo(200);
	}

	@Test
	void exclusaoDeClienteDeOutraUsuariaComAnamneseContinuaRetornando404() {
		long id = criarCliente(tokenAna, "Carla");
		jdbc.update("""
				INSERT INTO anamnese (cliente_id, versao, data_envio, declaracao_veracidade,
				data_confirmacao, versao_aviso_privacidade)
				VALUES (?, 1, now(), true, now(), '2026-01')""", id);

		verificarErro(enviar(HttpMethod.DELETE, URL + "/" + id, tokenBia, null), 404, URL + "/" + id);
	}

	@Test
	void exclusaoDeClienteInexistenteRetorna404() {
		verificarErro(enviar(HttpMethod.DELETE, URL + "/999999", tokenAna, null), 404, URL + "/999999");
	}

	// ---------- Isolamento entre usuárias ----------

	@Test
	void usuariaNaoAcessaClientesDeOutraUsuariaERecebe404() {
		long idDaAna = resposta201(enviar(HttpMethod.POST, URL, tokenAna, CORPO_VALIDO));
		String uri = URL + "/" + idDaAna;

		Resposta consulta = enviar(HttpMethod.GET, uri, tokenBia, null);
		Resposta atualizacao = enviar(HttpMethod.PUT, uri, tokenBia,
				"{\"nome\":\"Invadida\",\"telefone\":\"000\"}");
		Resposta exclusao = enviar(HttpMethod.DELETE, uri, tokenBia, null);
		Resposta listagem = enviar(HttpMethod.GET, URL, tokenBia, null);

		verificarErro(consulta, 404, uri);
		verificarErro(atualizacao, 404, uri);
		verificarErro(exclusao, 404, uri);
		assertThat(listagem.status()).isEqualTo(200);
		assertThat(listagem.json().size()).isZero();

		// O 404 de cliente alheio é igual ao de cliente inexistente
		Resposta inexistente = enviar(HttpMethod.GET, URL + "/999999", tokenBia, null);
		assertThat(consulta.json().get("message").asString())
				.isEqualTo(inexistente.json().get("message").asString());

		// O cliente da Ana permanece intacto
		Resposta daAna = enviar(HttpMethod.GET, uri, tokenAna, null);
		assertThat(daAna.status()).isEqualTo(200);
		assertThat(daAna.json().get("nome").asString()).isEqualTo("Carla");
		assertThat(contarClientes()).isEqualTo(1);
	}

	// ---------- Autenticação ----------

	private List<Resposta> chamarTodasAsRotas(String token) {
		List<Resposta> respostas = new ArrayList<>();
		respostas.add(enviar(HttpMethod.POST, URL, token, CORPO_VALIDO));
		respostas.add(enviar(HttpMethod.GET, URL, token, null));
		respostas.add(enviar(HttpMethod.GET, URL + "/1", token, null));
		respostas.add(enviar(HttpMethod.PUT, URL + "/1", token, CORPO_VALIDO));
		respostas.add(enviar(HttpMethod.DELETE, URL + "/1", token, null));
		return respostas;
	}

	private void verificarTodas401(List<Resposta> respostas) {
		assertThat(respostas).hasSize(5);
		for (Resposta resposta : respostas) {
			assertThat(resposta.status()).isEqualTo(401);
			assertThat(resposta.json().get("status").asInt()).isEqualTo(401);
		}
		assertThat(contarClientes()).isZero();
	}

	@Test
	void todasAsRotasExigemToken() {
		verificarTodas401(chamarTodasAsRotas(null));
	}

	@Test
	void todasAsRotasRejeitamTokenMalformado() {
		verificarTodas401(chamarTodasAsRotas("isto-nao-e-um-jwt"));
	}

	@Test
	void todasAsRotasRejeitamTokenComAssinaturaInvalida() {
		String token = JwtTestTokens.valido(OUTRO_SEGREDO, jwtProperties.issuer(), String.valueOf(idAna));

		verificarTodas401(chamarTodasAsRotas(token));
	}

	@Test
	void todasAsRotasRejeitamTokenExpirado() {
		Instant agora = Instant.now();
		String token = JwtTestTokens.criar(jwtProperties.secret(), MacAlgorithm.HS256, jwtProperties.issuer(),
				String.valueOf(idAna), agora.minusSeconds(7200), agora.minusSeconds(3600));

		verificarTodas401(chamarTodasAsRotas(token));
	}

	// ---------- Validação ----------

	private void verificarValidacao(Resposta resposta, String... camposComErro) {
		assertThat(resposta.status()).isEqualTo(400);
		List<String> campos = new ArrayList<>();
		resposta.json().get("errors").forEach(e -> campos.add(e.get("field").asString()));
		assertThat(campos).containsExactlyInAnyOrder(camposComErro);
	}

	@Test
	void cadastroSemNomeETelefoneRetorna400ComErrosPorCampo() {
		verificarValidacao(enviar(HttpMethod.POST, URL, tokenAna, "{}"), "nome", "telefone");
		verificarValidacao(enviar(HttpMethod.POST, URL, tokenAna, "{\"nome\":\"  \",\"telefone\":\"\"}"),
				"nome", "telefone");
		assertThat(contarClientes()).isZero();
	}

	@Test
	void cadastroComCamposInvalidosRetorna400() {
		String corpo = "{\"nome\":\"%s\",\"telefone\":\"%s\",\"email\":\"invalido\",\"dataNascimento\":\"2999-01-01\"}"
				.formatted("a".repeat(121), "1".repeat(21));

		verificarValidacao(enviar(HttpMethod.POST, URL, tokenAna, corpo),
				"nome", "telefone", "email", "dataNascimento");
		assertThat(contarClientes()).isZero();
	}

	@Test
	void atualizacaoComDadosInvalidosRetorna400ENaoAlteraOCliente() {
		long id = criarCliente(tokenAna, "Carla");

		verificarValidacao(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"nome\":\"\",\"telefone\":\"1\",\"email\":\"invalido\"}"), "nome", "email");
		assertThat(jdbc.queryForObject("SELECT nome FROM cliente WHERE id = ?", String.class, id))
				.isEqualTo("Carla");
	}

	@Test
	void corpoMalformadoOuDataInvalidaRetorna400() {
		assertThat(enviar(HttpMethod.POST, URL, tokenAna, "{\"nome\": \"Carla\"").status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, URL, tokenAna,
				"{\"nome\":\"Carla\",\"telefone\":\"1\",\"dataNascimento\":\"31/12/1990\"}").status())
				.isEqualTo(400);
	}

	@Test
	void idNaoNumericoRetorna400() {
		assertThat(enviar(HttpMethod.GET, URL + "/abc", tokenAna, null).status()).isEqualTo(400);
	}

	private long resposta201(Resposta resposta) {
		assertThat(resposta.status()).isEqualTo(201);
		return resposta.json().get("id").asLong();
	}

}
