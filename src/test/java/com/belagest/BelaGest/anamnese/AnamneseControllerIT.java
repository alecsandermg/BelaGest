package com.belagest.BelaGest.anamnese;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
@ExtendWith(OutputCaptureExtension.class)
class AnamneseControllerIT {

	private static final String SENHA = "SenhaSegura123";
	private static final String OUTRO_SEGREDO = "outro-segredo-ficticio-com-mais-de-32-bytes-ok";
	private static final String SAUDE = "DIAGNOSTICO-SIGILOSO-XYZ";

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
	private Long clienteAna;
	private Long clienteAna2;
	private Long clienteBia;

	// Outros ITs executam "DELETE FROM usuario/cliente"; as anamneses precisam sair antes (FK)
	@BeforeEach
	void prepararDados() {
		limpar();
		idAna = cadastrarUsuaria("ana@exemplo.com");
		cadastrarUsuaria("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
		clienteAna = criarCliente(tokenAna, "Carla");
		clienteAna2 = criarCliente(tokenAna, "Débora");
		clienteBia = criarCliente(tokenBia, "Elisa");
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
		Resposta resposta = enviar(HttpMethod.POST, "/api/clientes", token,
				"{\"nome\":\"%s\",\"telefone\":\"11999990000\"}".formatted(nome));
		assertThat(resposta.status()).isEqualTo(201);
		return resposta.json().get("id").asLong();
	}

	private static String url(Long clienteId) {
		return "/api/clientes/" + clienteId + "/anamneses";
	}

	private static String corpo(String resposta) {
		return """
				{"declaracaoVeracidade":true,"versaoAvisoPrivacidade":"2026-01","respostas":[
				{"codigoPergunta":"ALERGIA","pergunta":"Possui alguma alergia?","resposta":"%s","detalhes":"Detalhe %s"},
				{"codigoPergunta":"GESTANTE","pergunta":"Está gestante?","resposta":"Não"}]}
				""".formatted(resposta, resposta);
	}

	private Resposta criarFicha(String token, Long clienteId, String resposta) {
		Resposta criada = enviar(HttpMethod.POST, url(clienteId), token, corpo(resposta));
		assertThat(criada.status()).isEqualTo(201);
		return criada;
	}

	private long contarFichas() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM anamnese", Long.class);
	}

	private void verificarErro(Resposta resposta, int status, String path) {
		assertThat(resposta.status()).isEqualTo(status);
		JsonNode json = resposta.json();
		assertThat(json.get("status").asInt()).isEqualTo(status);
		assertThat(json.get("path").asString()).isEqualTo(path);
		assertThat(json.has("message")).isTrue();
	}

	// ---------- Criação e versionamento ----------

	@Test
	void criaFichaRetorna201ComVersao1EDadosRegistradosPeloServidor() {
		Resposta resposta = criarFicha(tokenAna, clienteAna, "Sim");

		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isPositive();
		assertThat(json.get("clienteId").asLong()).isEqualTo(clienteAna);
		assertThat(json.get("versao").asInt()).isEqualTo(1);
		assertThat(json.get("declaracaoVeracidade").asBoolean()).isTrue();
		assertThat(json.get("versaoAvisoPrivacidade").asString()).isEqualTo("2026-01");
		assertThat(json.get("dataEnvio").isNull()).isFalse();
		assertThat(json.get("dataConfirmacao").isNull()).isFalse();
		assertThat(json.get("dataCriacao").isNull()).isFalse();
		assertThat(json.get("respostas").size()).isEqualTo(2);
		assertThat(json.get("respostas").get(0).get("codigoPergunta").asString()).isEqualTo("ALERGIA");
		assertThat(json.get("respostas").get(0).get("resposta").asString()).isEqualTo("Sim");
		assertThat(json.get("respostas").get(0).get("detalhes").asString()).isEqualTo("Detalhe Sim");
		assertThat(json.get("respostas").get(1).get("detalhes").isNull()).isTrue();

		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM anamnese_resposta", Long.class)).isEqualTo(2);
	}

	@Test
	void fichasSucessivasRecebemVersoesSequenciais() {
		Resposta v1 = criarFicha(tokenAna, clienteAna, "Um");
		Resposta v2 = criarFicha(tokenAna, clienteAna, "Dois");
		Resposta v3 = criarFicha(tokenAna, clienteAna, "Três");
		Resposta outraCliente = criarFicha(tokenAna, clienteAna2, "Outra");

		assertThat(v1.json().get("versao").asInt()).isEqualTo(1);
		assertThat(v2.json().get("versao").asInt()).isEqualTo(2);
		assertThat(v3.json().get("versao").asInt()).isEqualTo(3);
		assertThat(outraCliente.json().get("versao").asInt()).isEqualTo(1);
	}

	@Test
	void criacaoIgnoraVersaoIdsEDatasEnviadosNoCorpo() {
		String corpo = """
				{"id":999,"versao":99,"usuarioId":%d,"clienteId":%d,"usuario_id":%d,
				"dataEnvio":"2000-01-01T00:00:00","dataConfirmacao":"2000-01-01T00:00:00",
				"declaracaoVeracidade":true,"versaoAvisoPrivacidade":"2026-01",
				"respostas":[{"codigoPergunta":"A","pergunta":"P","resposta":"R"}]}
				""".formatted(idAna, clienteBia, idAna);

		Resposta resposta = enviar(HttpMethod.POST, url(clienteAna), tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.json().get("versao").asInt()).isEqualTo(1);
		assertThat(resposta.json().get("id").asLong()).isNotEqualTo(999L);
		assertThat(resposta.json().get("clienteId").asLong()).isEqualTo(clienteAna);
		assertThat(resposta.json().get("dataEnvio").asString()).doesNotStartWith("2000");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM anamnese WHERE cliente_id = ?", Long.class,
				clienteBia)).isZero();
		assertThat(contarFichas()).isEqualTo(1);
	}

	@Test
	void respostasNaoExpoemIdentificadoresDeProprietaria() {
		Resposta criada = criarFicha(tokenAna, clienteAna, "Sim");
		Resposta lista = enviar(HttpMethod.GET, url(clienteAna), tokenAna, null);
		Resposta consulta = enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null);

		for (Resposta resposta : List.of(criada, lista, consulta)) {
			assertThat(resposta.corpo()).doesNotContainIgnoringCase("usuario");
			assertThat(resposta.corpo()).doesNotContain("\"" + idAna + "\"");
		}
	}

	// ---------- Listagem e consulta por versão ----------

	@Test
	void listaHistoricoEmOrdemDecrescenteSemExporRespostas() {
		criarFicha(tokenAna, clienteAna, SAUDE + "-1");
		criarFicha(tokenAna, clienteAna, SAUDE + "-2");
		criarFicha(tokenAna, clienteAna2, SAUDE + "-outra");

		Resposta resposta = enviar(HttpMethod.GET, url(clienteAna), tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		JsonNode json = resposta.json();
		assertThat(json.size()).isEqualTo(2);
		assertThat(json.get(0).get("versao").asInt()).isEqualTo(2);
		assertThat(json.get(1).get("versao").asInt()).isEqualTo(1);
		assertThat(json.get(0).has("id")).isTrue();
		assertThat(json.get(0).has("dataEnvio")).isTrue();
		assertThat(json.get(0).has("dataConfirmacao")).isTrue();
		assertThat(json.get(0).get("versaoAvisoPrivacidade").asString()).isEqualTo("2026-01");
		assertThat(resposta.corpo()).doesNotContain(SAUDE).doesNotContain("respostas");
	}

	@Test
	void listaVaziaRetorna200ComArrayVazio() {
		Resposta resposta = enviar(HttpMethod.GET, url(clienteAna), tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().isArray()).isTrue();
		assertThat(resposta.json().size()).isZero();
	}

	@Test
	void consultaVersaoEspecificaRetorna200ComRespostas() {
		criarFicha(tokenAna, clienteAna, "Primeira");
		criarFicha(tokenAna, clienteAna, "Segunda");

		Resposta v1 = enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null);
		Resposta v2 = enviar(HttpMethod.GET, url(clienteAna) + "/2", tokenAna, null);

		assertThat(v1.status()).isEqualTo(200);
		assertThat(v1.json().get("versao").asInt()).isEqualTo(1);
		assertThat(v1.json().get("respostas").get(0).get("resposta").asString()).isEqualTo("Primeira");
		assertThat(v2.json().get("versao").asInt()).isEqualTo(2);
		assertThat(v2.json().get("respostas").get(0).get("resposta").asString()).isEqualTo("Segunda");
	}

	@Test
	void consultaDeVersaoInexistenteRetorna404EVersaoNaoNumericaRetorna400() {
		criarFicha(tokenAna, clienteAna, "Sim");

		verificarErro(enviar(HttpMethod.GET, url(clienteAna) + "/9", tokenAna, null), 404,
				url(clienteAna) + "/9");
		assertThat(enviar(HttpMethod.GET, url(clienteAna) + "/0", tokenAna, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.GET, url(clienteAna) + "/abc", tokenAna, null).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, url(clienteAna2) + "/1", tokenAna, null).status()).isEqualTo(404);
	}

	// ---------- Imutabilidade ----------

	private List<Map<String, Object>> instantaneoDoBanco() {
		List<Map<String, Object>> linhas = new ArrayList<>();
		linhas.addAll(jdbc.queryForList("SELECT * FROM anamnese ORDER BY id"));
		linhas.addAll(jdbc.queryForList("SELECT * FROM anamnese_resposta ORDER BY id"));
		return linhas;
	}

	@Test
	void versoesAnterioresPermanecemInalteradasAoCriarNovasFichas() {
		criarFicha(tokenAna, clienteAna, "Original");
		String antesApi = enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null).corpo();
		List<Map<String, Object>> antesBanco = instantaneoDoBanco();

		criarFicha(tokenAna, clienteAna, "Alterada");
		criarFicha(tokenAna, clienteAna, "Mais recente");

		assertThat(enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null).corpo()).isEqualTo(antesApi);
		// As linhas da v1 (ficha e respostas) continuam idênticas no banco
		assertThat(instantaneoDoBanco()).containsAll(antesBanco);
		assertThat(contarFichas()).isEqualTo(3);
	}

	@Test
	void naoExistemRotasDeAtualizacaoNemExclusao() {
		criarFicha(tokenAna, clienteAna, "Original");
		List<Map<String, Object>> antes = instantaneoDoBanco();

		for (String uri : new String[] { url(clienteAna), url(clienteAna) + "/1" }) {
			for (HttpMethod metodo : new HttpMethod[] { HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE }) {
				assertThat(enviar(metodo, uri, tokenAna, corpo("Adulterada")).status())
						.as("%s %s", metodo, uri).isEqualTo(405);
			}
		}
		assertThat(instantaneoDoBanco()).isEqualTo(antes);
	}

	// ---------- Autenticação ----------

	private List<Resposta> chamarTodasAsRotas(String token) {
		return List.of(
				enviar(HttpMethod.POST, url(clienteAna), token, corpo("Sim")),
				enviar(HttpMethod.GET, url(clienteAna), token, null),
				enviar(HttpMethod.GET, url(clienteAna) + "/1", token, null));
	}

	private void verificarTodas401(List<Resposta> respostas) {
		assertThat(respostas).hasSize(3);
		for (Resposta resposta : respostas) {
			assertThat(resposta.status()).isEqualTo(401);
			assertThat(resposta.json().get("status").asInt()).isEqualTo(401);
		}
		assertThat(contarFichas()).isZero();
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

	// ---------- Isolamento entre usuárias ----------

	@Test
	void usuariaNaoAcessaFichasDeClienteDeOutraUsuariaERecebe404() {
		criarFicha(tokenAna, clienteAna, "Da Ana");
		List<Map<String, Object>> antes = instantaneoDoBanco();

		Resposta criacao = enviar(HttpMethod.POST, url(clienteAna), tokenBia, corpo("Invasão"));
		Resposta listagem = enviar(HttpMethod.GET, url(clienteAna), tokenBia, null);
		Resposta consulta = enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenBia, null);

		verificarErro(criacao, 404, url(clienteAna));
		verificarErro(listagem, 404, url(clienteAna));
		verificarErro(consulta, 404, url(clienteAna) + "/1");
		assertThat(consulta.corpo()).doesNotContain("Da Ana");
		assertThat(instantaneoDoBanco()).isEqualTo(antes);

		// O 404 de cliente alheia é igual ao de cliente inexistente
		Resposta inexistente = enviar(HttpMethod.GET, url(999_999L), tokenBia, null);
		assertThat(listagem.json().get("message").asString())
				.isEqualTo(inexistente.json().get("message").asString());
		assertThat(enviar(HttpMethod.POST, url(999_999L), tokenBia, corpo("X")).status()).isEqualTo(404);

		// A Ana continua enxergando a sua ficha
		assertThat(enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null).status()).isEqualTo(200);
	}

	@Test
	void cadaUsuariaTemHistoricoIndependenteComVersaoIniciandoEm1() {
		criarFicha(tokenAna, clienteAna, "Ana");

		Resposta daBia = criarFicha(tokenBia, clienteBia, "Bia");

		assertThat(daBia.json().get("versao").asInt()).isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, url(clienteBia), tokenBia, null).json().size()).isEqualTo(1);
		assertThat(enviar(HttpMethod.GET, url(clienteBia), tokenAna, null).status()).isEqualTo(404);
	}

	// ---------- Validação ----------

	private void verificarValidacao(String corpo, String... camposComErro) {
		Resposta resposta = enviar(HttpMethod.POST, url(clienteAna), tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(400);
		List<String> campos = new ArrayList<>();
		resposta.json().get("errors").forEach(e -> campos.add(e.get("field").asString()));
		assertThat(campos).containsExactlyInAnyOrder(camposComErro);
		assertThat(contarFichas()).isZero();
	}

	private static String ficha(String declaracao, String aviso, String respostas) {
		return "{\"declaracaoVeracidade\":%s,\"versaoAvisoPrivacidade\":%s,\"respostas\":%s}"
				.formatted(declaracao, aviso, respostas);
	}

	private static final String RESPOSTA_OK =
			"[{\"codigoPergunta\":\"A\",\"pergunta\":\"P\",\"resposta\":\"R\"}]";

	@Test
	void corpoVazioRetorna400ComErrosPorCampo() {
		verificarValidacao("{}", "declaracaoVeracidade", "versaoAvisoPrivacidade", "respostas");
	}

	@Test
	void declaracaoDeVeracidadeNaoConfirmadaRetorna400() {
		verificarValidacao(ficha("false", "\"2026-01\"", RESPOSTA_OK), "declaracaoVeracidade");
		verificarValidacao(ficha("null", "\"2026-01\"", RESPOSTA_OK), "declaracaoVeracidade");
	}

	@Test
	void versaoDoAvisoDePrivacidadeInvalidaRetorna400() {
		verificarValidacao(ficha("true", "\"  \"", RESPOSTA_OK), "versaoAvisoPrivacidade");
		verificarValidacao(ficha("true", "\"" + "v".repeat(31) + "\"", RESPOSTA_OK), "versaoAvisoPrivacidade");
	}

	@Test
	void respostasAusentesOuInvalidasRetornam400() {
		verificarValidacao(ficha("true", "\"2026-01\"", "[]"), "respostas");
		verificarValidacao(ficha("true", "\"2026-01\"", "[{}]"),
				"respostas[0].codigoPergunta", "respostas[0].pergunta", "respostas[0].resposta");
		verificarValidacao(ficha("true", "\"2026-01\"", "[{\"codigoPergunta\":\"" + "A".repeat(61)
				+ "\",\"pergunta\":\"" + "P".repeat(256) + "\",\"resposta\":\" \"}]"),
				"respostas[0].codigoPergunta", "respostas[0].pergunta", "respostas[0].resposta");
	}

	@Test
	void perguntaRespondidaMaisDeUmaVezRetorna400() {
		String duplicadas = "[{\"codigoPergunta\":\"A\",\"pergunta\":\"P\",\"resposta\":\"R\"},"
				+ "{\"codigoPergunta\":\"A\",\"pergunta\":\"P\",\"resposta\":\"R2\"}]";

		Resposta resposta = enviar(HttpMethod.POST, url(clienteAna), tokenAna,
				ficha("true", "\"2026-01\"", duplicadas));

		verificarErro(resposta, 400, url(clienteAna));
		assertThat(contarFichas()).isZero();
	}

	@Test
	void corpoMalformadoTipoIncorretoEIdNaoNumericoRetornam400() {
		assertThat(enviar(HttpMethod.POST, url(clienteAna), tokenAna, "{\"declaracaoVeracidade\": true").status())
				.isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, url(clienteAna), tokenAna,
				ficha("\"talvez\"", "\"2026-01\"", RESPOSTA_OK)).status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.POST, "/api/clientes/abc/anamneses", tokenAna, corpo("Sim")).status())
				.isEqualTo(400);
		assertThat(enviar(HttpMethod.GET, "/api/clientes/abc/anamneses", tokenAna, null).status())
				.isEqualTo(400);
		assertThat(contarFichas()).isZero();
	}

	// ---------- Dados de saúde fora dos logs ----------

	@Test
	void respostasDeSaudeNaoSaoRegistradasEmLogNemEmCasosDeErro(CapturedOutput output) {
		String comSaude = corpo(SAUDE);

		criarFicha(tokenAna, clienteAna, SAUDE);
		enviar(HttpMethod.GET, url(clienteAna) + "/1", tokenAna, null);
		enviar(HttpMethod.GET, url(clienteAna), tokenAna, null);
		// 400 por validação, por regra de negócio, por JSON malformado e 404 por propriedade
		enviar(HttpMethod.POST, url(clienteAna), tokenAna,
				comSaude.replace("\"declaracaoVeracidade\":true", "\"declaracaoVeracidade\":false"));
		enviar(HttpMethod.POST, url(clienteAna), tokenAna,
				comSaude.replace("\"GESTANTE\"", "\"ALERGIA\""));
		enviar(HttpMethod.POST, url(clienteAna), tokenAna, comSaude.substring(0, comSaude.length() - 20));
		enviar(HttpMethod.POST, url(clienteBia), tokenAna, comSaude);
		// Falha do banco no meio da gravação (NUL não é aceito em TEXT)
		Resposta falhaBanco = enviar(HttpMethod.POST, url(clienteAna2), tokenAna,
				corpo(SAUDE + "\\u0000" + "-fim"));

		assertThat(falhaBanco.status()).isGreaterThanOrEqualTo(400);
		assertThat(falhaBanco.corpo()).doesNotContain(SAUDE);
		assertThat(output.getAll()).doesNotContain(SAUDE);
	}

}
