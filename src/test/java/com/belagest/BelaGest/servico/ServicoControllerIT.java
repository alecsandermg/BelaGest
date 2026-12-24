package com.belagest.BelaGest.servico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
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
class ServicoControllerIT {

	private static final String URL = "/api/servicos";
	private static final String SENHA = "SenhaSegura123";

	private static final String CORPO_VALIDO = """
			{"nome":"Limpeza de pele","descricao":"Limpeza profunda","preco":150.50,"duracaoMinutos":60}
			""";

	private record Resposta(int status, String corpo, JsonMapper mapper) {

		JsonNode json() {
			return mapper.readTree(corpo);
		}

		List<String> nomes() {
			return StreamSupport.stream(json().spliterator(), false).map(n -> n.get("nome").asString()).toList();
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
	private Long idBia;

	// Outros ITs executam "DELETE FROM usuario"; os servicos precisam sair antes (FK)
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
		jdbc.update("DELETE FROM servico");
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

	private Long criarServico(String token, String nome) {
		Resposta resposta = enviar(HttpMethod.POST, URL, token,
				"{\"nome\":\"%s\",\"preco\":80.00,\"duracaoMinutos\":30}".formatted(nome));
		assertThat(resposta.status()).isEqualTo(201);
		return resposta.json().get("id").asLong();
	}

	private Long criarServicoInativo(String token, String nome) {
		Long id = criarServico(token, nome);
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", token, "{\"ativo\":false}").status())
				.isEqualTo(200);
		return id;
	}

	private Map<String, Object> linha(Long id) {
		return jdbc.queryForMap("SELECT * FROM servico WHERE id = ?", id);
	}

	private long contarServicos() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM servico", Long.class);
	}

	// ---------- Autenticação ----------

	@Test
	void requisicoesSemTokenRetornam401() {
		Long id = criarServico(tokenAna, "Existente");

		assertThat(enviar(HttpMethod.GET, URL, null, null).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.GET, URL + "/" + id, null, null).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.POST, URL, null, CORPO_VALIDO).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, null, CORPO_VALIDO).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", null, "{\"ativo\":false}").status())
				.isEqualTo(401);
		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, null, null).status()).isEqualTo(401);
		assertThat(enviar(HttpMethod.GET, URL, "token.invalido.xyz", null).status()).isEqualTo(401);
		assertThat(linha(id).get("ativo")).isEqualTo(true);
	}

	@Test
	void usuariaAutenticadaAcessaSeusServicos() {
		Long id = criarServico(tokenAna, "Meu serviço");

		Resposta resposta = enviar(HttpMethod.GET, URL, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.nomes()).containsExactly("Meu serviço");
		assertThat(resposta.json().get(0).get("id").asLong()).isEqualTo(id);
	}

	// ---------- Criação ----------

	@Test
	void criaServicoValidoERetorna201SemExporProprietaria() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, CORPO_VALIDO);

		assertThat(resposta.status()).isEqualTo(201);
		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isPositive();
		assertThat(json.get("nome").asString()).isEqualTo("Limpeza de pele");
		assertThat(json.get("descricao").asString()).isEqualTo("Limpeza profunda");
		assertThat(json.get("preco").decimalValue()).isEqualByComparingTo("150.50");
		assertThat(json.get("duracaoMinutos").asInt()).isEqualTo(60);
		assertThat(json.get("ativo").asBoolean()).isTrue();
		assertThat(json.get("dataCriacao").isNull()).isFalse();
		assertThat(json.get("dataAtualizacao").isNull()).isFalse();
		assertThat(resposta.corpo()).doesNotContain("usuario");
		assertThat(linha(json.get("id").asLong()).get("usuario_id")).isEqualTo(idAna);
	}

	@Test
	void ignoraUsuarioIdEAtivoEnviadosNoCorpo() {
		String corpo = """
				{"nome":"Massagem","preco":10,"duracaoMinutos":30,"usuarioId":%d,"ativo":false}
				""".formatted(idBia);

		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, corpo);

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.json().get("ativo").asBoolean()).isTrue();
		assertThat(linha(resposta.json().get("id").asLong()).get("usuario_id")).isEqualTo(idAna);
	}

	@Test
	void rejeitaNomePrecoEDuracaoInvalidosComStatus400() {
		String[] invalidos = {
				"{\"nome\":\"  \",\"preco\":10,\"duracaoMinutos\":30}",
				"{\"preco\":10,\"duracaoMinutos\":30}",
				"{\"nome\":\"%s\",\"preco\":10,\"duracaoMinutos\":30}".formatted("a".repeat(121)),
				"{\"nome\":\"X\",\"preco\":0,\"duracaoMinutos\":30}",
				"{\"nome\":\"X\",\"preco\":-5,\"duracaoMinutos\":30}",
				"{\"nome\":\"X\",\"preco\":10.123,\"duracaoMinutos\":30}",
				"{\"nome\":\"X\",\"duracaoMinutos\":30}",
				"{\"nome\":\"X\",\"preco\":10,\"duracaoMinutos\":0}",
				"{\"nome\":\"X\",\"preco\":10,\"duracaoMinutos\":-1}",
				"{\"nome\":\"X\",\"preco\":10}" };

		for (String corpo : invalidos) {
			assertThat(enviar(HttpMethod.POST, URL, tokenAna, corpo).status()).as(corpo).isEqualTo(400);
		}
		assertThat(contarServicos()).isZero();
	}

	// ---------- Listagem ----------

	@Test
	void listagemPadraoRetornaApenasAtivosDaUsuaria() {
		criarServico(tokenAna, "Ativo da Ana");
		criarServicoInativo(tokenAna, "Inativo da Ana");
		criarServico(tokenBia, "Ativo da Bia");

		Resposta resposta = enviar(HttpMethod.GET, URL, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.nomes()).containsExactly("Ativo da Ana");
	}

	@Test
	void incluirInativosRetornaAtivosEInativosApenasDaUsuaria() {
		criarServico(tokenAna, "Ativo da Ana");
		criarServicoInativo(tokenAna, "Inativo da Ana");
		criarServicoInativo(tokenBia, "Inativo da Bia");

		Resposta resposta = enviar(HttpMethod.GET, URL + "?incluirInativos=true", tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.nomes()).containsExactlyInAnyOrder("Ativo da Ana", "Inativo da Ana");
		assertThat(enviar(HttpMethod.GET, URL + "?incluirInativos=false", tokenAna, null).nomes())
				.containsExactly("Ativo da Ana");
	}

	@Test
	void listagemSemServicosRetornaListaVazia() {
		criarServico(tokenBia, "Da Bia");

		Resposta resposta = enviar(HttpMethod.GET, URL, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.corpo()).isEqualTo("[]");
	}

	// ---------- Consulta ----------

	@Test
	void buscaServicoDaUsuariaRetorna200() {
		Long id = criarServico(tokenAna, "Meu");

		Resposta resposta = enviar(HttpMethod.GET, URL + "/" + id, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().get("id").asLong()).isEqualTo(id);
		assertThat(resposta.json().get("nome").asString()).isEqualTo("Meu");
		assertThat(resposta.corpo()).doesNotContain("usuario");
	}

	@Test
	void buscaInexistenteEDeOutraUsuariaRetornam404Identico() {
		Long daBia = criarServico(tokenBia, "Da Bia");

		Resposta inexistente = enviar(HttpMethod.GET, URL + "/999999", tokenAna, null);
		Resposta alheio = enviar(HttpMethod.GET, URL + "/" + daBia, tokenAna, null);

		assertThat(inexistente.status()).isEqualTo(404);
		assertThat(alheio.status()).isEqualTo(404);
		assertThat(alheio.json().get("message").asString())
				.isEqualTo(inexistente.json().get("message").asString())
				.isEqualTo("Serviço não encontrado.");
	}

	// ---------- Atualização ----------

	@Test
	void atualizaDadosEPreservaDonaIdCriacaoEAtivacao() {
		Long id = criarServicoInativo(tokenAna, "Antes");
		Map<String, Object> antes = linha(id);

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"nome\":\"Depois\",\"descricao\":\"Nova\",\"preco\":99.90,\"duracaoMinutos\":45,"
						+ "\"usuarioId\":" + idBia + ",\"ativo\":true}");

		assertThat(resposta.status()).isEqualTo(200);
		JsonNode json = resposta.json();
		assertThat(json.get("id").asLong()).isEqualTo(id);
		assertThat(json.get("nome").asString()).isEqualTo("Depois");
		assertThat(json.get("descricao").asString()).isEqualTo("Nova");
		assertThat(json.get("preco").decimalValue()).isEqualByComparingTo("99.90");
		assertThat(json.get("duracaoMinutos").asInt()).isEqualTo(45);
		assertThat(json.get("ativo").asBoolean()).isFalse();

		Map<String, Object> depois = linha(id);
		assertThat(depois.get("usuario_id")).isEqualTo(idAna);
		assertThat(depois.get("ativo")).isEqualTo(false);
		assertThat(depois.get("data_criacao")).isEqualTo(antes.get("data_criacao"));
		assertThat(((Timestamp) depois.get("data_atualizacao")).after((Timestamp) antes.get("data_atualizacao")))
				.isTrue();
	}

	@Test
	void atualizacaoInvalidaRetorna400SemAlterarDados() {
		Long id = criarServico(tokenAna, "Original");

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"nome\":\"\",\"preco\":0,\"duracaoMinutos\":0}");

		assertThat(resposta.status()).isEqualTo(400);
		assertThat(linha(id).get("nome")).isEqualTo("Original");
	}

	@Test
	void atualizarServicoDeOutraUsuariaOuInexistenteRetorna404() {
		Long daBia = criarServico(tokenBia, "Da Bia");

		assertThat(enviar(HttpMethod.PUT, URL + "/" + daBia, tokenAna, CORPO_VALIDO).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.PUT, URL + "/999999", tokenAna, CORPO_VALIDO).status()).isEqualTo(404);
		assertThat(linha(daBia).get("nome")).isEqualTo("Da Bia");
	}

	// ---------- Ativação ----------

	@Test
	void patchDesativaEReativaServico() {
		Long id = criarServico(tokenAna, "Alternado");
		String uri = URL + "/" + id + "/ativacao";

		Resposta desativado = enviar(HttpMethod.PATCH, uri, tokenAna, "{\"ativo\":false}");
		assertThat(desativado.status()).isEqualTo(200);
		assertThat(desativado.json().get("ativo").asBoolean()).isFalse();
		assertThat(linha(id).get("ativo")).isEqualTo(false);

		Resposta reativado = enviar(HttpMethod.PATCH, uri, tokenAna, "{\"ativo\":true}");
		assertThat(reativado.status()).isEqualTo(200);
		assertThat(reativado.json().get("ativo").asBoolean()).isTrue();
		assertThat(linha(id).get("ativo")).isEqualTo(true);
	}

	@Test
	void patchInvalidoRetorna400() {
		Long id = criarServico(tokenAna, "Ativo");
		String uri = URL + "/" + id + "/ativacao";

		assertThat(enviar(HttpMethod.PATCH, uri, tokenAna, "{}").status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.PATCH, uri, tokenAna, "{\"ativo\":null}").status()).isEqualTo(400);
		assertThat(enviar(HttpMethod.PATCH, uri, tokenAna, "{\"ativo\":\"talvez\"}").status()).isEqualTo(400);
		assertThat(linha(id).get("ativo")).isEqualTo(true);
	}

	@Test
	void patchDeServicoDeOutraUsuariaOuInexistenteRetorna404() {
		Long daBia = criarServico(tokenBia, "Da Bia");

		assertThat(enviar(HttpMethod.PATCH, URL + "/" + daBia + "/ativacao", tokenAna, "{\"ativo\":false}").status())
				.isEqualTo(404);
		assertThat(enviar(HttpMethod.PATCH, URL + "/999999/ativacao", tokenAna, "{\"ativo\":false}").status())
				.isEqualTo(404);
		assertThat(linha(daBia).get("ativo")).isEqualTo(true);
	}

	// ---------- Exclusão lógica ----------

	@Test
	void deleteRetorna204EDesativaLogicamente() {
		Long id = criarServico(tokenAna, "Para desativar");

		Resposta resposta = enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(204);
		assertThat(contarServicos()).isEqualTo(1);
		assertThat(linha(id).get("ativo")).isEqualTo(false);
		assertThat(enviar(HttpMethod.GET, URL, tokenAna, null).nomes()).isEmpty();
		assertThat(enviar(HttpMethod.GET, URL + "?incluirInativos=true", tokenAna, null).nomes())
				.containsExactly("Para desativar");
	}

	@Test
	void deleteRepetidoContinuaSendoSucessoESemExclusaoFisica() {
		Long id = criarServico(tokenAna, "Repetido");

		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null).status()).isEqualTo(204);
		Object atualizacao = linha(id).get("data_atualizacao");
		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null).status()).isEqualTo(204);

		assertThat(contarServicos()).isEqualTo(1);
		assertThat(linha(id).get("ativo")).isEqualTo(false);
		assertThat(linha(id).get("data_atualizacao")).isEqualTo(atualizacao);
	}

	@Test
	void deleteDeServicoDeOutraUsuariaOuInexistenteRetorna404() {
		Long daBia = criarServico(tokenBia, "Da Bia");

		assertThat(enviar(HttpMethod.DELETE, URL + "/" + daBia, tokenAna, null).status()).isEqualTo(404);
		assertThat(enviar(HttpMethod.DELETE, URL + "/999999", tokenAna, null).status()).isEqualTo(404);
		assertThat(linha(daBia).get("ativo")).isEqualTo(true);
	}

}
