package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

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
class CategoriaFinanceiraControllerIT {

	private static final String URL = "/api/categorias-financeiras";
	private static final String SENHA = "SenhaSegura123";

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

	@BeforeEach
	void prepararDados() {
		limpar();
		idAna = cadastrarUsuaria("ana@exemplo.com");
		idBia = cadastrarUsuaria("bia@exemplo.com");
		tokenAna = login("ana@exemplo.com");
		tokenBia = login("bia@exemplo.com");
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM lancamento_status_historico");
		jdbc.update("DELETE FROM lancamento_financeiro");
		jdbc.update("DELETE FROM despesa_recorrente");
		jdbc.update("DELETE FROM categoria_financeira");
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
		if (corpo != null) {
			spec = spec.contentType(MediaType.APPLICATION_JSON);
			spec.body(corpo);
		}
		EntityExchangeResult<String> result = spec.exchange().returnResult(String.class);
		return new Resposta(result.getStatus().value(), result.getResponseBody(), jsonMapper);
	}

	private Long criar(String token, String nome, String tipo) {
		Resposta r = enviar(HttpMethod.POST, URL, token, "{\"nome\":\"%s\",\"tipo\":\"%s\"}".formatted(nome, tipo));
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		return r.json().get("id").asLong();
	}

	private Long idPorNome(String token, String nome) {
		Resposta r = enviar(HttpMethod.GET, URL + "?incluirInativas=true", token, null);
		for (JsonNode categoria : r.json()) {
			if (categoria.get("nome").asString().equals(nome)) {
				return categoria.get("id").asLong();
			}
		}
		throw new IllegalStateException("categoria não encontrada: " + nome);
	}

	private long contar(Long usuarioId) {
		return jdbc.queryForObject("SELECT count(*) FROM categoria_financeira WHERE usuario_id = ?", Long.class,
				usuarioId);
	}

	// ---------- Autenticação ----------

	@Test
	void requisicoesSemTokenOuComTokenInvalidoRetornam401SemCriarNada() {
		for (String token : new String[] { null, "token.invalido.xyz" }) {
			assertThat(enviar(HttpMethod.GET, URL, token, null).status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.POST, URL, token, "{\"nome\":\"X\",\"tipo\":\"RECEITA\"}").status())
					.isEqualTo(401);
			assertThat(enviar(HttpMethod.PUT, URL + "/1", token, "{\"nome\":\"X\"}").status()).isEqualTo(401);
			assertThat(enviar(HttpMethod.PATCH, URL + "/1/ativacao", token, "{\"ativa\":false}").status())
					.isEqualTo(401);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM categoria_financeira", Long.class)).isZero();
	}

	// ---------- Listagem e categorias padrão ----------

	@Test
	void primeiroAcessoListaAsDezCategoriasPadraoDaUsuaria() {
		Resposta resposta = enviar(HttpMethod.GET, URL, tokenAna, null);

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.nomes()).hasSize(10).contains("Serviços", "Venda de produtos", "Outros recebimentos",
				"Aluguel", "Materiais e insumos", "Equipamentos", "Marketing", "Água e energia",
				"Internet e telefone", "Outros gastos");
		JsonNode primeira = resposta.json().get(0);
		assertThat(primeira.get("id").asLong()).isPositive();
		assertThat(primeira.get("ativa").asBoolean()).isTrue();
		assertThat(primeira.get("dataCriacao").isNull()).isFalse();
		assertThat(primeira.has("usuarioId")).isFalse();
		assertThat(contar(idAna)).isEqualTo(10);
		assertThat(contar(idBia)).isZero();
	}

	@Test
	void repetirOAcessoNaoDuplicaECadaUsuariaVeApenasAsSuas() {
		enviar(HttpMethod.GET, URL, tokenAna, null);
		enviar(HttpMethod.GET, URL, tokenAna, null);
		enviar(HttpMethod.GET, URL, tokenBia, null);
		criar(tokenBia, "Brindes", "DESPESA");

		assertThat(contar(idAna)).isEqualTo(10);
		assertThat(contar(idBia)).isEqualTo(11);
		assertThat(enviar(HttpMethod.GET, URL, tokenAna, null).nomes()).doesNotContain("Brindes");
		assertThat(enviar(HttpMethod.GET, URL, tokenBia, null).nomes()).contains("Brindes");
	}

	@Test
	void filtraPorTipoEIncluiInativasSomenteQuandoPedido() {
		Long aluguel = idPorNome(tokenAna, "Aluguel");
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + aluguel + "/ativacao", tokenAna, "{\"ativa\":false}")
				.status()).isEqualTo(200);

		Resposta receitas = enviar(HttpMethod.GET, URL + "?tipo=RECEITA", tokenAna, null);
		Resposta despesas = enviar(HttpMethod.GET, URL + "?tipo=DESPESA", tokenAna, null);
		Resposta todasInclusiveInativas = enviar(HttpMethod.GET, URL + "?incluirInativas=true", tokenAna, null);
		Resposta despesasComInativas = enviar(HttpMethod.GET, URL + "?tipo=DESPESA&incluirInativas=true", tokenAna,
				null);

		assertThat(receitas.nomes()).hasSize(3);
		assertThat(despesas.nomes()).hasSize(6).doesNotContain("Aluguel");
		assertThat(todasInclusiveInativas.nomes()).hasSize(10).contains("Aluguel");
		assertThat(despesasComInativas.nomes()).hasSize(7).contains("Aluguel");
		for (JsonNode categoria : receitas.json()) {
			assertThat(categoria.get("tipo").asString()).isEqualTo("RECEITA");
		}
	}

	@Test
	void tipoInvalidoNaListagemRetorna400() {
		Resposta resposta = enviar(HttpMethod.GET, URL + "?tipo=ESTORNO", tokenAna, null);

		assertThat(resposta.status()).isEqualTo(400);
		assertThat(resposta.json().get("status").asInt()).isEqualTo(400);
	}

	// ---------- Criação ----------

	@Test
	void criaCategoriaERetorna201ComEstruturaEIgnoraUsuarioIdDoCorpo() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna,
				"{\"nome\":\"  Brindes  \",\"tipo\":\"DESPESA\",\"usuarioId\":%d}".formatted(idBia));

		assertThat(resposta.status()).isEqualTo(201);
		JsonNode json = resposta.json();
		assertThat(json.get("nome").asString()).isEqualTo("Brindes");
		assertThat(json.get("tipo").asString()).isEqualTo("DESPESA");
		assertThat(json.get("ativa").asBoolean()).isTrue();
		assertThat(json.has("usuarioId")).isFalse();
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM categoria_financeira WHERE id = ?", Long.class,
				json.get("id").asLong())).isEqualTo(idAna);
		assertThat(contar(idBia)).isZero();
	}

	@Test
	void dadosInvalidosNaCriacaoRetornam400SemCriarNada() {
		String[] invalidos = {
				"{\"nome\":\"\",\"tipo\":\"DESPESA\"}",
				"{\"nome\":\"   \",\"tipo\":\"DESPESA\"}",
				"{\"tipo\":\"DESPESA\"}",
				"{\"nome\":\"" + "x".repeat(81) + "\",\"tipo\":\"DESPESA\"}",
				"{\"nome\":\"Brindes\"}",
				"{\"nome\":\"Brindes\",\"tipo\":\"ESTORNO\"}",
				"{\"nome\":\"Brindes\",\"tipo\":\"qualquer\"}",
				"{\"nome\":\"Brindes\",\"tipo\":",
		};
		for (String corpo : invalidos) {
			Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna, corpo);
			assertThat(resposta.status()).as(corpo).isEqualTo(400);
			assertThat(resposta.json().get("message").asString()).isNotBlank();
		}
		// O primeiro acesso não foi disparado por nenhuma requisição inválida
		assertThat(contar(idAna)).isZero();
	}

	@Test
	void nomeComOitentaCaracteresEhAceito() {
		Resposta resposta = enviar(HttpMethod.POST, URL, tokenAna,
				"{\"nome\":\"" + "x".repeat(80) + "\",\"tipo\":\"DESPESA\"}");

		assertThat(resposta.status()).isEqualTo(201);
	}

	@Test
	void nomeDuplicadoSemDiferenciarCaixaRetorna409EOutroTipoOuUsuariaSaoPermitidos() {
		criar(tokenAna, "Brindes", "DESPESA");

		Resposta duplicada = enviar(HttpMethod.POST, URL, tokenAna, "{\"nome\":\"bRiNdEs\",\"tipo\":\"DESPESA\"}");
		Resposta contraPadrao = enviar(HttpMethod.POST, URL, tokenAna, "{\"nome\":\"ALUGUEL\",\"tipo\":\"DESPESA\"}");

		assertThat(duplicada.status()).isEqualTo(409);
		assertThat(duplicada.json().get("error").asString()).isEqualTo("Conflict");
		assertThat(contraPadrao.status()).isEqualTo(409);
		assertThat(enviar(HttpMethod.POST, URL, tokenAna, "{\"nome\":\"Brindes\",\"tipo\":\"RECEITA\"}").status())
				.isEqualTo(201);
		assertThat(enviar(HttpMethod.POST, URL, tokenBia, "{\"nome\":\"Brindes\",\"tipo\":\"DESPESA\"}").status())
				.isEqualTo(201);
		assertThat(contar(idAna)).isEqualTo(12);
	}

	// ---------- Renomeação ----------

	@Test
	void renomeiaCategoria() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, "{\"nome\":\"  Presentes \"}");

		assertThat(resposta.status()).isEqualTo(200);
		assertThat(resposta.json().get("nome").asString()).isEqualTo("Presentes");
		assertThat(resposta.json().get("tipo").asString()).isEqualTo("DESPESA");
		assertThat(resposta.json().get("id").asLong()).isEqualTo(id);
	}

	@Test
	void renomearComDadosInvalidosRetorna400() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		for (String corpo : new String[] { "{\"nome\":\"\"}", "{}", "{\"nome\":\"" + "x".repeat(81) + "\"}",
				"{\"nome\":" }) {
			assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, corpo).status()).as(corpo).isEqualTo(400);
		}
		assertThat(jdbc.queryForObject("SELECT nome FROM categoria_financeira WHERE id = ?", String.class, id))
				.isEqualTo("Brindes");
	}

	@Test
	void tentativaDeAlterarOTipoRetorna400ESemEfeito() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna,
				"{\"nome\":\"Outro\",\"tipo\":\"RECEITA\"}");

		assertThat(resposta.status()).isEqualTo(400);
		assertThat(jdbc.queryForMap("SELECT nome, tipo FROM categoria_financeira WHERE id = ?", id))
				.containsEntry("nome", "Brindes").containsEntry("tipo", "DESPESA");
		// Informar o mesmo tipo é aceito
		assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, "{\"nome\":\"Outro\",\"tipo\":\"DESPESA\"}")
				.status()).isEqualTo(200);
	}

	@Test
	void renomearParaNomeExistenteRetorna409() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		Resposta resposta = enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, "{\"nome\":\"aluguel\"}");

		assertThat(resposta.status()).isEqualTo(409);
		assertThat(jdbc.queryForObject("SELECT nome FROM categoria_financeira WHERE id = ?", String.class, id))
				.isEqualTo("Brindes");
	}

	// ---------- Ativação ----------

	@Test
	void desativaEReativaCategoria() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		Resposta desativada = enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", tokenAna, "{\"ativa\":false}");
		assertThat(desativada.status()).isEqualTo(200);
		assertThat(desativada.json().get("ativa").asBoolean()).isFalse();
		assertThat(enviar(HttpMethod.GET, URL, tokenAna, null).nomes()).doesNotContain("Brindes");
		assertThat(enviar(HttpMethod.GET, URL + "?incluirInativas=true", tokenAna, null).nomes()).contains("Brindes");

		Resposta reativada = enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", tokenAna, "{\"ativa\":true}");
		assertThat(reativada.json().get("ativa").asBoolean()).isTrue();
		assertThat(contar(idAna)).isEqualTo(11);
	}

	@Test
	void desativarCategoriaUsadaPorRecorrenciaAtivaRetorna409() {
		Long aluguel = idPorNome(tokenAna, "Aluguel");
		jdbc.update("""
				INSERT INTO despesa_recorrente (usuario_id, categoria_id, descricao, valor, dia_vencimento,
				    competencia_inicio)
				VALUES (?, ?, 'Aluguel do salão', 1500.00, 5, '2027-01-01')""", idAna, aluguel);

		Resposta resposta = enviar(HttpMethod.PATCH, URL + "/" + aluguel + "/ativacao", tokenAna, "{\"ativa\":false}");

		assertThat(resposta.status()).isEqualTo(409);
		assertThat(resposta.json().get("message").asString()).contains("recorrente");
		assertThat(jdbc.queryForObject("SELECT ativa FROM categoria_financeira WHERE id = ?", Boolean.class, aluguel))
				.isTrue();

		jdbc.update("UPDATE despesa_recorrente SET ativa = false, data_desativacao = now()");
		assertThat(enviar(HttpMethod.PATCH, URL + "/" + aluguel + "/ativacao", tokenAna, "{\"ativa\":false}")
				.status()).isEqualTo(200);
	}

	@Test
	void ativacaoSemOCampoOuComValorInvalidoRetorna400() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		for (String corpo : new String[] { "{}", "{\"ativa\":null}", "{\"ativa\":\"talvez\"}", "" }) {
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", tokenAna, corpo).status())
					.as(corpo).isEqualTo(400);
		}
	}

	// ---------- Isolamento, inexistentes e exclusão ----------

	@Test
	void categoriaDeOutraUsuariaOuInexistenteRetorna404SemAlterarNada() {
		Long deBia = idPorNome(tokenBia, "Aluguel");
		enviar(HttpMethod.GET, URL, tokenAna, null);

		for (Long id : new Long[] { deBia, Long.MAX_VALUE, 0L }) {
			assertThat(enviar(HttpMethod.PUT, URL + "/" + id, tokenAna, "{\"nome\":\"Invasão\"}").status())
					.as("PUT " + id).isEqualTo(404);
			assertThat(enviar(HttpMethod.PATCH, URL + "/" + id + "/ativacao", tokenAna, "{\"ativa\":false}")
					.status()).as("PATCH " + id).isEqualTo(404);
		}
		assertThat(jdbc.queryForMap("SELECT nome, ativa FROM categoria_financeira WHERE id = ?", deBia))
				.containsEntry("nome", "Aluguel").containsEntry("ativa", true);
	}

	@Test
	void naoHaEndpointDeExclusaoECategoriasPermanecemArmazenadas() {
		Long id = criar(tokenAna, "Brindes", "DESPESA");

		assertThat(enviar(HttpMethod.DELETE, URL + "/" + id, tokenAna, null).status()).isEqualTo(405);
		assertThat(enviar(HttpMethod.DELETE, URL, tokenAna, null).status()).isEqualTo(405);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM categoria_financeira WHERE id = ?", Long.class, id))
				.isEqualTo(1);
	}

	@Test
	void respostasDeErroUsamOFormatoPadraoDaApi() {
		Resposta resposta = enviar(HttpMethod.PUT, URL + "/999999", tokenAna, "{\"nome\":\"X\"}");

		JsonNode json = resposta.json();
		assertThat(resposta.status()).isEqualTo(404);
		assertThat(json.get("status").asInt()).isEqualTo(404);
		assertThat(json.get("error").asString()).isEqualTo("Not Found");
		assertThat(json.get("message").asString()).isEqualTo("Categoria financeira não encontrada.");
		assertThat(json.get("path").asString()).isEqualTo(URL + "/999999");
		assertThat(json.get("timestamp").isNull()).isFalse();
	}
}
