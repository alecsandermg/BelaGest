package com.belagest.BelaGest.anamnese;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;

import com.belagest.BelaGest.anamnese.dto.AnamneseCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseDetalheDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseResumoDTO;
import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class AnamneseServiceIT {

	@Autowired
	private AnamneseService service;

	@Autowired
	private ClienteRepository clienteRepository;

	@Autowired
	private UsuarioRepository usuarioRepository;

	@Autowired
	private JdbcTemplate jdbc;

	private Usuario ana;
	private Usuario bia;
	private Cliente carla;
	private Cliente debora;
	private Cliente elisa;

	// Outros ITs executam "DELETE FROM usuario/cliente"; as anamneses precisam sair antes (FK)
	@BeforeEach
	void prepararDados() {
		limpar();
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
		carla = criarCliente(ana, "Carla");
		debora = criarCliente(ana, "Débora");
		elisa = criarCliente(bia, "Elisa");
		autenticarComo(ana);
	}

	@AfterEach
	void limpar() {
		SecurityContextHolder.clearContext();
		jdbc.update("DELETE FROM anamnese_resposta");
		jdbc.update("DELETE FROM anamnese");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	private Usuario criarUsuario(String email) {
		Usuario usuario = new Usuario();
		usuario.setNome("Usuária");
		usuario.setEmail(email);
		usuario.setSenhaHash("hash");
		return usuarioRepository.save(usuario);
	}

	private Cliente criarCliente(Usuario dona, String nome) {
		Cliente cliente = new Cliente();
		cliente.setUsuario(dona);
		cliente.setNome(nome);
		cliente.setTelefone("11999990000");
		return clienteRepository.save(cliente);
	}

	// UsuarioAtual lê o JWT do SecurityContext (por thread), como numa requisição real
	private static void autenticarComo(Usuario usuario) {
		Jwt jwt = Jwt.withTokenValue("token-de-teste")
				.header("alg", "HS256")
				.subject(String.valueOf(usuario.getId()))
				.issuedAt(Instant.now())
				.expiresAt(Instant.now().plusSeconds(600))
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
	}

	private static AnamneseCriacaoDTO ficha(String resposta) {
		return new AnamneseCriacaoDTO(true, "2026-01", List.of(
				new AnamneseItemCriacaoDTO("ALERGIA", "Possui alergia?", resposta, "Detalhe " + resposta),
				new AnamneseItemCriacaoDTO("GESTANTE", "Gestante?", "Não", null)));
	}

	private long contar(String tabela) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Long.class);
	}

	// ---------- Geração sequencial e histórico ----------

	@Test
	void geraVersoesSequenciaisIniciandoEm1EPreservaAsAnteriores() {
		AnamneseDetalheDTO v1 = service.criar(carla.getId(), ficha("Sim"));
		AnamneseDetalheDTO v2 = service.criar(carla.getId(), ficha("Não"));
		AnamneseDetalheDTO v3 = service.criar(carla.getId(), ficha("Talvez"));

		assertThat(v1.versao()).isEqualTo(1);
		assertThat(v2.versao()).isEqualTo(2);
		assertThat(v3.versao()).isEqualTo(3);
		assertThat(contar("anamnese")).isEqualTo(3);
		assertThat(contar("anamnese_resposta")).isEqualTo(6);

		// As versões anteriores permanecem íntegras
		AnamneseDetalheDTO releitura1 = service.buscarPorVersao(carla.getId(), 1);
		assertThat(releitura1.id()).isEqualTo(v1.id());
		assertThat(releitura1.dataEnvio()).isEqualTo(v1.dataEnvio());
		assertThat(releitura1.respostas().get(0).resposta()).isEqualTo("Sim");
		assertThat(releitura1.respostas().get(0).detalhes()).isEqualTo("Detalhe Sim");
		assertThat(service.buscarPorVersao(carla.getId(), 2).respostas().get(0).resposta()).isEqualTo("Não");
	}

	@Test
	void versaoDeCadaClienteEIndependente() {
		service.criar(carla.getId(), ficha("Sim"));
		service.criar(carla.getId(), ficha("Sim"));

		assertThat(service.criar(debora.getId(), ficha("Sim")).versao()).isEqualTo(1);
	}

	@Test
	void persisteFichaERespostasComDatasECamposDeConfirmacao() {
		AnamneseDetalheDTO criada = service.criar(carla.getId(), ficha("Sim"));

		assertThat(criada.clienteId()).isEqualTo(carla.getId());
		assertThat(criada.declaracaoVeracidade()).isTrue();
		assertThat(criada.versaoAvisoPrivacidade()).isEqualTo("2026-01");
		assertThat(criada.dataEnvio()).isNotNull();
		assertThat(criada.dataConfirmacao()).isNotNull();
		assertThat(criada.dataCriacao()).isNotNull();
		assertThat(criada.respostas()).extracting(r -> r.codigoPergunta())
				.containsExactly("ALERGIA", "GESTANTE");
		assertThat(jdbc.queryForObject("SELECT versao_aviso_privacidade FROM anamnese WHERE id = ?",
				String.class, criada.id())).isEqualTo("2026-01");
	}

	@Test
	void listaHistoricoEmOrdemDecrescenteDeVersao() {
		service.criar(carla.getId(), ficha("Sim"));
		service.criar(carla.getId(), ficha("Não"));

		List<AnamneseResumoDTO> historico = service.listar(carla.getId());

		assertThat(historico).extracting(AnamneseResumoDTO::versao).containsExactly(2, 1);
		assertThat(service.listar(debora.getId())).isEmpty();
	}

	@Test
	void consultaDeVersaoInexistenteLancaNaoEncontrada() {
		service.criar(carla.getId(), ficha("Sim"));

		assertThatThrownBy(() -> service.buscarPorVersao(carla.getId(), 2))
				.isInstanceOf(AnamneseNaoEncontradaException.class);
		assertThatThrownBy(() -> service.buscarPorVersao(debora.getId(), 1))
				.isInstanceOf(AnamneseNaoEncontradaException.class);
	}

	// ---------- Isolamento entre usuárias ----------

	@Test
	void usuariaNaoCriaListaNemConsultaFichasDeClienteDeOutraUsuaria() {
		service.criar(carla.getId(), ficha("Sim"));

		autenticarComo(bia);

		assertThatThrownBy(() -> service.criar(carla.getId(), ficha("Invasão")))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.listar(carla.getId()))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.buscarPorVersao(carla.getId(), 1))
				.isInstanceOf(AnamneseNaoEncontradaException.class);

		// A ficha da Ana permanece única e intacta
		assertThat(contar("anamnese")).isEqualTo(1);
		autenticarComo(ana);
		assertThat(service.buscarPorVersao(carla.getId(), 1).respostas().get(0).resposta()).isEqualTo("Sim");
	}

	@Test
	void cadaUsuariaTemSeuProprioHistoricoComVersaoIniciandoEm1() {
		service.criar(carla.getId(), ficha("Ana"));
		autenticarComo(bia);

		AnamneseDetalheDTO daBia = service.criar(elisa.getId(), ficha("Bia"));

		assertThat(daBia.versao()).isEqualTo(1);
		assertThat(service.listar(elisa.getId())).hasSize(1);
		assertThatThrownBy(() -> service.listar(carla.getId()))
				.isInstanceOf(ClienteNaoEncontradoException.class);
	}

	@Test
	void clienteInexistenteRetornaNaoEncontrada() {
		assertThatThrownBy(() -> service.criar(999_999L, ficha("Sim")))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThat(contar("anamnese")).isZero();
	}

	// ---------- Regras de entrada ----------

	@Test
	void rejeitaDeclaracaoNaoConfirmadaSemGravarNada() {
		AnamneseCriacaoDTO semDeclaracao = new AnamneseCriacaoDTO(false, "2026-01", ficha("Sim").respostas());

		assertThatThrownBy(() -> service.criar(carla.getId(), semDeclaracao))
				.isInstanceOf(AnamneseInvalidaException.class);
		assertThat(contar("anamnese")).isZero();
	}

	// ---------- Falha transacional ----------

	@Test
	void falhaAoGravarUmaRespostaDesfazTodaAFicha() {
		// O PostgreSQL rejeita o caractere NUL em TEXT: o erro ocorre no INSERT da 2ª resposta,
		// depois que a ficha e a 1ª resposta já foram enviadas ao banco dentro da transação.
		AnamneseCriacaoDTO comFalha = new AnamneseCriacaoDTO(true, "2026-01", List.of(
				new AnamneseItemCriacaoDTO("ALERGIA", "Possui alergia?", "Sim", null),
				new AnamneseItemCriacaoDTO("GESTANTE", "Gestante?", "Resposta com \u0000 inválido", null)));

		assertThatThrownBy(() -> service.criar(carla.getId(), comFalha))
				.isInstanceOf(RuntimeException.class);

		assertThat(contar("anamnese")).isZero();
		assertThat(contar("anamnese_resposta")).isZero();
		// O fluxo segue normal: a próxima ficha ainda é a versão 1
		assertThat(service.criar(carla.getId(), ficha("Sim")).versao()).isEqualTo(1);
		assertThat(contar("anamnese_resposta")).isEqualTo(2);
	}

	// ---------- Concorrência ----------

	@Test
	void criacoesSimultaneasGeramVersoesDistintasESequenciais() throws Exception {
		int tarefas = 6;
		ExecutorService executor = Executors.newFixedThreadPool(tarefas);
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<Integer>> futuros = new ArrayList<>();

		try {
			for (int i = 0; i < tarefas; i++) {
				String resposta = "Resposta " + i;
				Callable<Integer> tarefa = () -> {
					autenticarComo(ana);
					try {
						largada.await();
						return service.criar(carla.getId(), ficha(resposta)).versao();
					}
					finally {
						SecurityContextHolder.clearContext();
					}
				};
				futuros.add(executor.submit(tarefa));
			}
			largada.countDown();

			List<Integer> versoes = new ArrayList<>();
			for (Future<Integer> futuro : futuros) {
				versoes.add(futuro.get(60, TimeUnit.SECONDS));
			}

			assertThat(versoes).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6);
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(contar("anamnese")).isEqualTo(tarefas);
		assertThat(contar("anamnese_resposta")).isEqualTo(tarefas * 2L);
		assertThat(jdbc.queryForList(
				"SELECT versao FROM anamnese WHERE cliente_id = ? ORDER BY versao", Integer.class, carla.getId()))
				.containsExactly(1, 2, 3, 4, 5, 6);
	}

	@Test
	void criacoesSimultaneasParaClientesDiferentesNaoInterferemEntreSi() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(4);
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<Integer>> futuros = new ArrayList<>();

		try {
			for (Cliente cliente : new Cliente[] { carla, carla, debora, debora }) {
				futuros.add(executor.submit(() -> {
					autenticarComo(ana);
					try {
						largada.await();
						return service.criar(cliente.getId(), ficha("Sim")).versao();
					}
					finally {
						SecurityContextHolder.clearContext();
					}
				}));
			}
			largada.countDown();

			List<Integer> versoes = new ArrayList<>();
			for (Future<Integer> futuro : futuros) {
				versoes.add(futuro.get(60, TimeUnit.SECONDS));
			}
			assertThat(versoes).containsExactlyInAnyOrder(1, 1, 2, 2);
		}
		finally {
			executor.shutdownNow();
		}
	}

}
