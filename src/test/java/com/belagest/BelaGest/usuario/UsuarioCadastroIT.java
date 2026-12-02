package com.belagest.BelaGest.usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.belagest.BelaGest.support.PostgresTestConfig;

@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class UsuarioCadastroIT {

	private static final String URL = "/api/usuarios";
	private static final String SENHA = "SenhaSegura123";

	@Autowired
	private RestTestClient client;

	@Autowired
	private JdbcTemplate jdbc;

	private record Resposta(int status, String corpo) {
	}

	@BeforeEach
	void limparUsuarios() {
		jdbc.update("DELETE FROM usuario");
	}

	private static String json(String email, String senha) {
		return """
				{"nome":"Maria","email":"%s","senha":"%s",
				"telefone":"11999990000","nomeNegocio":"Studio Maria"}
				""".formatted(email, senha);
	}

	private Resposta cadastrar(String email, String senha) {
		EntityExchangeResult<String> result = client.post().uri(URL)
				.contentType(MediaType.APPLICATION_JSON)
				.body(json(email, senha))
				.exchange()
				.returnResult(String.class);

		return new Resposta(result.getStatus().value(), result.getResponseBody());
	}

	private Resposta requisitar(HttpMethod metodo, String uri) {
		EntityExchangeResult<String> result = client.method(metodo).uri(uri)
				.exchange()
				.returnResult(String.class);

		return new Resposta(result.getStatus().value(), result.getResponseBody());
	}

	private int contarUsuarios() {
		return jdbc.queryForObject("SELECT count(*) FROM usuario", Integer.class);
	}

	@Test
	void cadastroValidoRetorna201EPersisteSenhaComoHashBCrypt() {
		Resposta resposta = cadastrar("maria@exemplo.com", SENHA);

		assertThat(resposta.status()).isEqualTo(201);
		assertThat(resposta.corpo())
				.contains("\"email\":\"maria@exemplo.com\"")
				.doesNotContain("senha")
				.doesNotContain("senhaHash")
				.doesNotContain(SENHA)
				.doesNotContain("$2");

		assertThat(contarUsuarios()).isEqualTo(1);
		var linha = jdbc.queryForMap(
				"SELECT nome, email, senha_hash, telefone, nome_negocio, data_criacao FROM usuario");
		assertThat(linha.get("nome")).isEqualTo("Maria");
		assertThat(linha.get("email")).isEqualTo("maria@exemplo.com");
		assertThat(linha.get("telefone")).isEqualTo("11999990000");
		assertThat(linha.get("nome_negocio")).isEqualTo("Studio Maria");
		assertThat(linha.get("data_criacao")).isNotNull();

		String hash = (String) linha.get("senha_hash");
		assertThat(hash).isNotEqualTo(SENHA).matches("^\\$2[aby]\\$\\d{2}\\$.{53}$");
		assertThat(new BCryptPasswordEncoder().matches(SENHA, hash)).isTrue();
	}

	@Test
	void emailDuplicadoRetorna409() {
		assertThat(cadastrar("maria@exemplo.com", SENHA).status()).isEqualTo(201);

		Resposta resposta = cadastrar("maria@exemplo.com", SENHA);

		assertThat(resposta.status()).isEqualTo(409);
		assertThat(resposta.corpo()).contains("Este e-mail já está cadastrado.");
		assertThat(contarUsuarios()).isEqualTo(1);
	}

	@Test
	void emailComCapitalizacaoDiferenteRetorna409() {
		assertThat(cadastrar("maria@exemplo.com", SENHA).status()).isEqualTo(201);

		Resposta resposta = cadastrar("MaRiA@ExEmPlO.CoM", SENHA);

		assertThat(resposta.status()).isEqualTo(409);
		assertThat(contarUsuarios()).isEqualTo(1);
	}

	@Test
	void cadastrosSimultaneosComMesmoEmailRetornamUm201EUm409() throws Exception {
		CountDownLatch pronto = new CountDownLatch(2);
		CountDownLatch largada = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		Callable<Resposta> tarefa = () -> {
			pronto.countDown();
			largada.await();
			return cadastrar("concorrente@exemplo.com", SENHA);
		};

		try {
			List<Future<Resposta>> futuros = new ArrayList<>();
			futuros.add(executor.submit(tarefa));
			futuros.add(executor.submit(tarefa));

			assertThat(pronto.await(10, TimeUnit.SECONDS)).isTrue();
			largada.countDown();

			List<Integer> status = new ArrayList<>();
			for (Future<Resposta> futuro : futuros) {
				status.add(futuro.get(30, TimeUnit.SECONDS).status());
			}

			assertThat(status).containsExactlyInAnyOrder(201, 409);
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(contarUsuarios()).isEqualTo(1);
	}

	@Test
	void senhaComExatamente72BytesUtf8EAceita() {
		String senha = "ç".repeat(36);
		assertThat(senha.getBytes(StandardCharsets.UTF_8)).hasSize(72);

		Resposta resposta = cadastrar("bytes72@exemplo.com", senha);

		assertThat(resposta.status()).isEqualTo(201);
		String hash = jdbc.queryForObject(
				"SELECT senha_hash FROM usuario WHERE email = ?", String.class, "bytes72@exemplo.com");
		assertThat(new BCryptPasswordEncoder().matches(senha, hash)).isTrue();
	}

	@Test
	void senhaComMaisDe72BytesUtf8Retorna400() {
		String senha = "ç".repeat(37);
		assertThat(senha.getBytes(StandardCharsets.UTF_8)).hasSize(74);

		Resposta resposta = cadastrar("bytes74@exemplo.com", senha);

		assertThat(resposta.status()).isEqualTo(400);
		assertThat(resposta.corpo()).doesNotContain(senha);
		assertThat(contarUsuarios()).isZero();
	}

	@Test
	void errosDeValidacaoEConflitoNaoSaoConvertidosEm403() {
		assertThat(cadastrar("nao-e-email", SENHA).status()).isEqualTo(400);

		EntityExchangeResult<String> malformado = client.post().uri(URL)
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"nome\":")
				.exchange()
				.returnResult(String.class);
		assertThat(malformado.getStatus().value()).isEqualTo(400);

		cadastrar("maria@exemplo.com", SENHA);
		assertThat(cadastrar("maria@exemplo.com", SENHA).status()).isEqualTo(409);
	}

	@Test
	void cadastroEPublicoSemAutenticacaoNemCsrf() {
		// O cliente não envia credenciais nem token CSRF
		assertThat(cadastrar("publico@exemplo.com", SENHA).status()).isEqualTo(201);
	}

	@Test
	void getErrorNaoRetorna403SemAutenticacao() {
		Resposta resposta = requisitar(HttpMethod.GET, "/error");

		assertThat(resposta.status()).isNotIn(401, 403);
	}

	@Test
	void rotaProtegidaContinuaExigindoAutenticacao() {
		Resposta resposta = requisitar(HttpMethod.GET, "/api/usuarios");

		assertThat(resposta.status()).isEqualTo(401);

		Resposta outraRota = requisitar(HttpMethod.GET, "/api/qualquer-rota-protegida");
		assertThat(outraRota.status()).isEqualTo(401);
	}

}
