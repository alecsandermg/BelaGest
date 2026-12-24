package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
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

import com.belagest.BelaGest.financeiro.dto.CategoriaAtualizacaoRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaResponse;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

/** Regras de categorias financeiras em PostgreSQL real, com a usuária vinda do JWT. */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class CategoriaFinanceiraServiceIT {

	private static final List<String> RECEITAS_PADRAO = List.of("Serviços", "Venda de produtos",
			"Outros recebimentos");
	private static final List<String> DESPESAS_PADRAO = List.of("Aluguel", "Materiais e insumos", "Equipamentos",
			"Marketing", "Água e energia", "Internet e telefone", "Outros gastos");

	@Autowired
	private CategoriaFinanceiraService service;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private JdbcTemplate jdbc;

	private ExecutorService executor;
	private Usuario ana;
	private Usuario bia;

	@BeforeEach
	void prepararDados() {
		limpar();
		executor = Executors.newFixedThreadPool(8);
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
		autenticarComo(ana);
	}

	@AfterEach
	void limpar() {
		SecurityContextHolder.clearContext();
		if (executor != null) {
			executor.shutdownNow();
		}
		jdbc.update("DELETE FROM lancamento_status_historico");
		jdbc.update("DELETE FROM lancamento_financeiro");
		jdbc.update("DELETE FROM despesa_recorrente");
		jdbc.update("DELETE FROM categoria_financeira");
		jdbc.update("DELETE FROM usuario");
	}

	// ------------------------------------------------------------------ apoio

	private Usuario criarUsuario(String email) {
		Usuario usuario = new Usuario();
		usuario.setNome("Usuária");
		usuario.setEmail(email);
		usuario.setSenhaHash("hash");
		return usuarios.save(usuario);
	}

	private static void autenticarComo(Usuario usuario) {
		Jwt jwt = Jwt.withTokenValue("token-de-teste")
				.header("alg", "HS256")
				.subject(String.valueOf(usuario.getId()))
				.issuedAt(java.time.Instant.now())
				.expiresAt(java.time.Instant.now().plusSeconds(600))
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
	}

	private <T> Future<T> como(Usuario usuario, Callable<T> tarefa) {
		return executor.submit(() -> {
			autenticarComo(usuario);
			try {
				return tarefa.call();
			}
			finally {
				SecurityContextHolder.clearContext();
			}
		});
	}

	private long contar(Usuario dona) {
		return jdbc.queryForObject("SELECT count(*) FROM categoria_financeira WHERE usuario_id = ?", Long.class,
				dona.getId());
	}

	private List<String> nomes(List<CategoriaResponse> categorias) {
		return categorias.stream().map(CategoriaResponse::nome).toList();
	}

	private CategoriaResponse criar(String nome, TipoCategoria tipo) {
		return service.criar(new CategoriaRequest(nome, tipo));
	}

	private CategoriaResponse porNome(String nome) {
		return service.listar(null, true).stream().filter(c -> c.nome().equals(nome)).findFirst().orElseThrow();
	}

	private Long recorrencia(Usuario dona, Long categoriaId, boolean ativa) {
		Long id = jdbc.queryForObject("""
				INSERT INTO despesa_recorrente (usuario_id, categoria_id, descricao, valor, dia_vencimento,
				    competencia_inicio)
				VALUES (?, ?, 'Aluguel do salão', 100.00, 5, '2027-01-01') RETURNING id""",
				Long.class, dona.getId(), categoriaId);
		if (!ativa) {
			jdbc.update("UPDATE despesa_recorrente SET ativa = false, data_desativacao = now() WHERE id = ?", id);
		}
		return id;
	}

	// ------------------------------------------------------------------ categorias padrão

	@Test
	void primeiroAcessoCriaTodasAsCategoriasPadraoDaUsuaria() {
		assertThat(contar(ana)).isZero();

		List<CategoriaResponse> todas = service.listar(null, false);

		assertThat(todas).hasSize(10);
		assertThat(todas).allSatisfy(c -> assertThat(c.ativa()).isTrue());
		assertThat(nomes(service.listar(TipoCategoria.RECEITA, false)))
				.containsExactlyInAnyOrderElementsOf(RECEITAS_PADRAO);
		assertThat(nomes(service.listar(TipoCategoria.DESPESA, false)))
				.containsExactlyInAnyOrderElementsOf(DESPESAS_PADRAO);
		assertThat(contar(ana)).isEqualTo(10);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM categoria_financeira WHERE usuario_id = ? AND tipo = 'RECEITA'",
				Long.class, ana.getId())).isEqualTo(3);
	}

	@Test
	void acessosRepetidosNaoDuplicamCategorias() {
		for (int i = 0; i < 4; i++) {
			service.listar(null, true);
			service.listar(TipoCategoria.DESPESA, false);
		}
		criar("Brindes", TipoCategoria.DESPESA);
		service.renomear(porNome("Marketing").id(), new CategoriaAtualizacaoRequest("Divulgação", null));
		service.alterarAtivacao(porNome("Equipamentos").id(), false);
		service.listar(null, true);

		assertThat(contar(ana)).isEqualTo(11);
	}

	@Test
	void criarUmaCategoriaNoPrimeiroAcessoTambemCriaOsPadroes() {
		criar("Brindes", TipoCategoria.DESPESA);

		assertThat(contar(ana)).isEqualTo(11);
		assertThat(nomes(service.listar(null, true))).contains("Brindes", "Serviços", "Aluguel");
	}

	@Test
	void primeiroAcessoSimultaneoNaoGeraDuplicatas() throws Exception {
		int tentativas = 8;
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<List<CategoriaResponse>>> futuros = new ArrayList<>();
		for (int i = 0; i < tentativas; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return service.listar(null, true);
			}));
		}
		largada.countDown();

		for (Future<List<CategoriaResponse>> futuro : futuros) {
			assertThat(futuro.get(30, TimeUnit.SECONDS)).hasSize(10);
		}
		assertThat(contar(ana)).isEqualTo(10);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM (SELECT 1 FROM categoria_financeira WHERE usuario_id = ?
				GROUP BY tipo, lower(nome) HAVING count(*) > 1) d""", Long.class, ana.getId())).isZero();
	}

	@Test
	void primeiroAcessoSimultaneoMisturandoLeituraECriacaoMantemUmUnicoConjunto() throws Exception {
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<?>> futuros = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return service.listar(null, true);
			}));
		}
		for (int i = 0; i < 4; i++) {
			String nome = "Extra " + i;
			futuros.add(como(ana, () -> {
				largada.await();
				return criar(nome, TipoCategoria.DESPESA);
			}));
		}
		largada.countDown();
		for (Future<?> futuro : futuros) {
			futuro.get(30, TimeUnit.SECONDS);
		}

		assertThat(contar(ana)).isEqualTo(14);
	}

	@Test
	void categoriaPadraoDesativadaNaoEhRecriada() {
		Long aluguel = porNome("Aluguel").id();
		service.alterarAtivacao(aluguel, false);

		service.listar(null, false);
		service.listar(null, true);

		assertThat(contar(ana)).isEqualTo(10);
		assertThat(nomes(service.listar(TipoCategoria.DESPESA, false))).doesNotContain("Aluguel");
		assertThat(service.listar(TipoCategoria.DESPESA, true))
				.filteredOn(c -> c.nome().equals("Aluguel")).singleElement()
				.satisfies(c -> assertThat(c.ativa()).isFalse());
	}

	@Test
	void categoriaPadraoRenomeadaNaoEhRecriadaComONomeOriginal() {
		service.renomear(porNome("Aluguel").id(), new CategoriaAtualizacaoRequest("Moradia do negócio", null));

		service.listar(null, true);

		assertThat(contar(ana)).isEqualTo(10);
		assertThat(nomes(service.listar(null, true))).contains("Moradia do negócio").doesNotContain("Aluguel");
	}

	@Test
	void cadaUsuariaTemSeuProprioConjuntoSemCompartilhamento() {
		List<CategoriaResponse> deAna = service.listar(null, true);
		autenticarComo(bia);
		List<CategoriaResponse> deBia = service.listar(null, true);

		assertThat(deAna).hasSize(10);
		assertThat(deBia).hasSize(10);
		assertThat(deAna).extracting(CategoriaResponse::id)
				.doesNotContainAnyElementsOf(deBia.stream().map(CategoriaResponse::id).toList());
		assertThat(jdbc.queryForObject("SELECT count(DISTINCT usuario_id) FROM categoria_financeira", Long.class))
				.isEqualTo(2);

		// Alterações de uma usuária não aparecem para a outra
		service.alterarAtivacao(deBia.get(0).id(), false);
		autenticarComo(ana);
		assertThat(service.listar(null, false)).hasSize(10);
	}

	// ------------------------------------------------------------------ listagem

	@Test
	void listaPorTipoEIncluiInativasSomenteQuandoPedido() {
		service.alterarAtivacao(porNome("Serviços").id(), false);
		service.alterarAtivacao(porNome("Marketing").id(), false);

		assertThat(service.listar(TipoCategoria.RECEITA, false)).hasSize(2);
		assertThat(service.listar(TipoCategoria.DESPESA, false)).hasSize(6);
		assertThat(service.listar(null, false)).hasSize(8);
		assertThat(service.listar(TipoCategoria.RECEITA, true)).hasSize(3);
		assertThat(service.listar(TipoCategoria.DESPESA, true)).hasSize(7);
		assertThat(service.listar(null, true)).hasSize(10);
		assertThat(service.listar(TipoCategoria.RECEITA, true)).allMatch(c -> c.tipo() == TipoCategoria.RECEITA);
	}

	@Test
	void listagemEstaOrdenadaPorNomeSemDiferenciarCaixa() {
		criar("abacaxi", TipoCategoria.DESPESA);
		criar("Zebra", TipoCategoria.DESPESA);

		List<String> despesas = nomes(service.listar(TipoCategoria.DESPESA, false));

		assertThat(despesas).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
		assertThat(despesas.get(0)).isEqualTo("abacaxi");
	}

	// ------------------------------------------------------------------ criação

	@Test
	void criaCategoriaPersonalizadaAparadaEAtiva() {
		CategoriaResponse criada = criar("  Brindes  ", TipoCategoria.DESPESA);

		assertThat(criada.nome()).isEqualTo("Brindes");
		assertThat(criada.tipo()).isEqualTo(TipoCategoria.DESPESA);
		assertThat(criada.ativa()).isTrue();
		assertThat(criada.dataCriacao()).isNotNull();
		assertThat(jdbc.queryForObject("SELECT nome FROM categoria_financeira WHERE id = ?", String.class, criada.id()))
				.isEqualTo("Brindes");
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM categoria_financeira WHERE id = ?", Long.class,
				criada.id())).isEqualTo(ana.getId());
	}

	@Test
	void nomeDuplicadoSemDiferenciarCaixaOuEspacosEhRejeitadoMesmoContraAsPadrao() {
		criar("Brindes", TipoCategoria.DESPESA);

		for (String nome : List.of("brindes", "BRINDES", " Brindes ", "aLuGuEl")) {
			assertThatThrownBy(() -> criar(nome, TipoCategoria.DESPESA))
					.as(nome).isInstanceOf(CategoriaNomeDuplicadoException.class);
		}
		assertThat(contar(ana)).isEqualTo(11);
	}

	@Test
	void mesmoNomeEhPermitidoEmOutroTipoEEmOutraUsuaria() {
		criar("Brindes", TipoCategoria.DESPESA);

		assertThat(criar("Brindes", TipoCategoria.RECEITA).tipo()).isEqualTo(TipoCategoria.RECEITA);
		// "Serviços" já é receita padrão; como despesa é outro tipo
		assertThat(criar("Serviços", TipoCategoria.DESPESA).tipo()).isEqualTo(TipoCategoria.DESPESA);
		autenticarComo(bia);
		assertThat(criar("Brindes", TipoCategoria.DESPESA).id()).isNotNull();
	}

	@Test
	void criacaoSimultaneaDoMesmoNomeGeraApenasUmaCategoria() throws Exception {
		service.listar(null, false); // padrão já criado: o teste foca a disputa pelo nome
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<CategoriaResponse>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			String nome = i % 2 == 0 ? "Brindes" : "BRINDES";
			futuros.add(como(ana, () -> {
				largada.await();
				return criar(nome, TipoCategoria.DESPESA);
			}));
		}
		largada.countDown();

		int sucessos = 0;
		int conflitos = 0;
		for (Future<CategoriaResponse> futuro : futuros) {
			try {
				futuro.get(30, TimeUnit.SECONDS);
				sucessos++;
			}
			catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(CategoriaNomeDuplicadoException.class);
				conflitos++;
			}
		}
		assertThat(sucessos).isEqualTo(1);
		assertThat(conflitos).isEqualTo(5);
		assertThat(contar(ana)).isEqualTo(11);
	}

	// ------------------------------------------------------------------ renomeação

	@Test
	void renomeiaCategoriaSemAlterarTipoEAtivacao() {
		CategoriaResponse original = criar("Brindes", TipoCategoria.DESPESA);

		CategoriaResponse renomeada = service.renomear(original.id(),
				new CategoriaAtualizacaoRequest("  Presentes  ", TipoCategoria.DESPESA));

		assertThat(renomeada.nome()).isEqualTo("Presentes");
		assertThat(renomeada.tipo()).isEqualTo(TipoCategoria.DESPESA);
		assertThat(renomeada.ativa()).isTrue();
		assertThat(renomeada.id()).isEqualTo(original.id());
		assertThat(jdbc.queryForObject("SELECT nome FROM categoria_financeira WHERE id = ?", String.class,
				original.id())).isEqualTo("Presentes");
	}

	@Test
	void renomearParaNomeExistenteDoMesmoTipoEhConflitoEOutroTipoNao() {
		CategoriaResponse brindes = criar("Brindes", TipoCategoria.DESPESA);

		assertThatThrownBy(() -> service.renomear(brindes.id(), new CategoriaAtualizacaoRequest("ALUGUEL", null)))
				.isInstanceOf(CategoriaNomeDuplicadoException.class);
		// "Serviços" existe apenas como receita
		assertThat(service.renomear(brindes.id(), new CategoriaAtualizacaoRequest("Serviços", null)).nome())
				.isEqualTo("Serviços");
	}

	@Test
	void renomearSomenteAsLetrasOuParaOMesmoNomeEPermitido() {
		CategoriaResponse brindes = criar("Brindes", TipoCategoria.DESPESA);

		assertThat(service.renomear(brindes.id(), new CategoriaAtualizacaoRequest("BRINDES", null)).nome())
				.isEqualTo("BRINDES");
		assertThat(service.renomear(brindes.id(), new CategoriaAtualizacaoRequest("BRINDES", null)).nome())
				.isEqualTo("BRINDES");
	}

	@Test
	void tipoNaoPodeSerAlteradoEOBancoPermaneceIntacto() {
		CategoriaResponse brindes = criar("Brindes", TipoCategoria.DESPESA);

		assertThatThrownBy(() -> service.renomear(brindes.id(),
				new CategoriaAtualizacaoRequest("Outro nome", TipoCategoria.RECEITA)))
				.isInstanceOf(CategoriaTipoImutavelException.class);

		assertThat(jdbc.queryForMap("SELECT nome, tipo FROM categoria_financeira WHERE id = ?", brindes.id()))
				.containsEntry("nome", "Brindes").containsEntry("tipo", "DESPESA");
	}

	@Test
	void renomearNaoAlteraLancamentosExistentes() {
		Long receita = porNome("Serviços").id();
		Long lancamento = jdbc.queryForObject("""
				INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, descricao, valor,
				    data_vencimento)
				VALUES (?, 'RECEITA', 'PENDENTE', ?, 'Atendimento de sábado', 80.00, CURRENT_DATE) RETURNING id""",
				Long.class, ana.getId(), receita);

		service.renomear(receita, new CategoriaAtualizacaoRequest("Atendimentos", null));

		var linha = jdbc.queryForMap("SELECT categoria_id, descricao, valor, status FROM lancamento_financeiro WHERE id = ?",
				lancamento);
		assertThat(linha.get("categoria_id")).isEqualTo(receita);
		assertThat(linha.get("descricao")).isEqualTo("Atendimento de sábado");
		assertThat((java.math.BigDecimal) linha.get("valor")).isEqualByComparingTo("80.00");
		assertThat(linha.get("status")).isEqualTo("PENDENTE");
	}

	// ------------------------------------------------------------------ ativação

	@Test
	void desativaEReativaAMesmaCategoriaSemRemovela() {
		CategoriaResponse brindes = criar("Brindes", TipoCategoria.DESPESA);

		assertThat(service.alterarAtivacao(brindes.id(), false).ativa()).isFalse();
		assertThat(contar(ana)).isEqualTo(11);
		assertThat(nomes(service.listar(TipoCategoria.DESPESA, false))).doesNotContain("Brindes");
		assertThat(nomes(service.listar(TipoCategoria.DESPESA, true))).contains("Brindes");
		assertThat(jdbc.queryForObject("SELECT ativa FROM categoria_financeira WHERE id = ?", Boolean.class,
				brindes.id())).isFalse();

		assertThat(service.alterarAtivacao(brindes.id(), true).ativa()).isTrue();
		assertThat(nomes(service.listar(TipoCategoria.DESPESA, false))).contains("Brindes");
	}

	@Test
	void ativacaoEhIdempotente() {
		CategoriaResponse brindes = criar("Brindes", TipoCategoria.DESPESA);
		var atualizacao = jdbc.queryForObject("SELECT data_atualizacao FROM categoria_financeira WHERE id = ?",
				java.sql.Timestamp.class, brindes.id());

		assertThat(service.alterarAtivacao(brindes.id(), true).ativa()).isTrue();

		assertThat(jdbc.queryForObject("SELECT data_atualizacao FROM categoria_financeira WHERE id = ?",
				java.sql.Timestamp.class, brindes.id())).isEqualTo(atualizacao);
		service.alterarAtivacao(brindes.id(), false);
		assertThat(service.alterarAtivacao(brindes.id(), false).ativa()).isFalse();
	}

	@Test
	void desativacaoEhBloqueadaPorRecorrenciaAtivaDaCategoria() {
		Long aluguel = porNome("Aluguel").id();
		recorrencia(ana, aluguel, true);

		assertThatThrownBy(() -> service.alterarAtivacao(aluguel, false)).isInstanceOf(CategoriaEmUsoException.class);

		assertThat(jdbc.queryForObject("SELECT ativa FROM categoria_financeira WHERE id = ?", Boolean.class, aluguel))
				.isTrue();
	}

	@Test
	void desativacaoEhPermitidaSemRecorrenciaAtivaDaCategoria() {
		Long aluguel = porNome("Aluguel").id();
		Long marketing = porNome("Marketing").id();
		recorrencia(ana, aluguel, false); // recorrência desativada não bloqueia
		recorrencia(ana, marketing, true); // recorrência ativa de outra categoria não bloqueia

		assertThat(service.alterarAtivacao(aluguel, false).ativa()).isFalse();
		assertThat(service.alterarAtivacao(porNome("Equipamentos").id(), false).ativa()).isFalse();
	}

	@Test
	void desativacaoLiberadaQuandoARecorrenciaEhDesativada() {
		Long aluguel = porNome("Aluguel").id();
		Long recorrencia = recorrencia(ana, aluguel, true);
		assertThatThrownBy(() -> service.alterarAtivacao(aluguel, false)).isInstanceOf(CategoriaEmUsoException.class);

		jdbc.update("UPDATE despesa_recorrente SET ativa = false, data_desativacao = now() WHERE id = ?", recorrencia);

		assertThat(service.alterarAtivacao(aluguel, false).ativa()).isFalse();
	}

	@Test
	void recorrenciaDeOutraUsuariaNaoBloqueiaADesativacao() {
		Long aluguelDeAna = porNome("Aluguel").id();
		autenticarComo(bia);
		Long aluguelDeBia = porNome("Aluguel").id();
		recorrencia(bia, aluguelDeBia, true);
		autenticarComo(ana);

		assertThat(service.alterarAtivacao(aluguelDeAna, false).ativa()).isFalse();
	}

	// ------------------------------------------------------------------ isolamento e exclusão

	@Test
	void categoriaDeOutraUsuariaOuInexistenteEhNaoEncontrada() {
		autenticarComo(bia);
		Long deBia = porNome("Aluguel").id();
		autenticarComo(ana);
		service.listar(null, false);

		for (Long id : new Long[] { deBia, Long.MAX_VALUE, 0L, -1L }) {
			assertThatThrownBy(() -> service.renomear(id, new CategoriaAtualizacaoRequest("Invasão", null)))
					.as("renomear " + id).isInstanceOf(CategoriaNaoEncontradaException.class);
			assertThatThrownBy(() -> service.alterarAtivacao(id, false))
					.as("ativação " + id).isInstanceOf(CategoriaNaoEncontradaException.class);
		}
		assertThat(jdbc.queryForObject("SELECT nome FROM categoria_financeira WHERE id = ?", String.class, deBia))
				.isEqualTo("Aluguel");
		assertThat(jdbc.queryForObject("SELECT ativa FROM categoria_financeira WHERE id = ?", Boolean.class, deBia))
				.isTrue();
	}

	@Test
	void naoExisteOperacaoDeExclusaoNoRepositorioNemNoService() {
		for (Class<?> tipo : List.of(CategoriaFinanceiraRepository.class, CategoriaFinanceiraService.class)) {
			for (Method metodo : tipo.getMethods()) {
				assertThat(metodo.getName().toLowerCase()).as(tipo.getSimpleName() + "." + metodo.getName())
						.doesNotStartWith("delete").doesNotStartWith("remove").doesNotContain("excluir");
			}
		}
	}

	@Test
	void usuariaNaoAutenticadaNaoAcessaCategorias() {
		SecurityContextHolder.clearContext();

		assertThatThrownBy(() -> service.listar(null, false))
				.isInstanceOf(org.springframework.security.core.AuthenticationException.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM categoria_financeira", Long.class)).isZero();
	}
}
