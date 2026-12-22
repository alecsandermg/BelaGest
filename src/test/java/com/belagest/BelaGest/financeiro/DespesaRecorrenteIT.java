package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.belagest.BelaGest.config.RecorrenciaProperties;
import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteRequest;
import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoEdicaoRequest;

/** Despesas recorrentes e geração mensal (datas fixas passadas ao gerador), em PostgreSQL real. */
class DespesaRecorrenteIT extends LancamentoITBase {

	private static final LocalDate JAN = LocalDate.of(2026, 1, 1);

	@Autowired
	private DespesaRecorrenteService recorrentes;

	@Autowired
	private GeradorDespesasRecorrentes gerador;

	@Autowired
	private OcorrenciaRecorrenteGravador gravador;

	@Autowired
	private DespesaRecorrenteRepository repositorio;

	@Autowired
	private RecorrenciaProperties configurado;

	@Autowired
	private java.time.Clock clock;

	private DespesaRecorrenteRequest pedido(String valor, int dia, Integer antecedencia, LocalDate inicio,
			LocalDate fim) {
		return new DespesaRecorrenteRequest("Aluguel do salão", bd(valor), despesaAna, dia, antecedencia, inicio, fim);
	}

	private DespesaRecorrenteResponse criar(String valor, int dia, Integer antecedencia, LocalDate inicio,
			LocalDate fim) {
		return recorrentes.criar(pedido(valor, dia, antecedencia, inicio, fim));
	}

	private List<Map<String, Object>> geradas(Long recorrenteId) {
		return jdbc.queryForList("""
				SELECT id, status, competencia, data_vencimento, valor, descricao, categoria_id, usuario_id
				FROM lancamento_financeiro WHERE despesa_recorrente_id = ? ORDER BY competencia""", recorrenteId);
	}

	private List<LocalDate> competencias(Long recorrenteId) {
		return geradas(recorrenteId).stream().map(l -> ((java.sql.Date) l.get("competencia")).toLocalDate()).toList();
	}

	// ------------------------------------------------------------------ gestão

	@Test
	void criaListaBuscaAtualizaEDesativa() {
		DespesaRecorrenteResponse criada = criar("1500.00", 10, null, LocalDate.of(2026, 3, 1), null);

		assertThat(criada.id()).isNotNull();
		assertThat(criada.ativa()).isTrue();
		assertThat(criada.antecedenciaDias()).isEqualTo(5); // padrão
		assertThat(criada.diaVencimento()).isEqualTo(10);
		assertThat(criada.competenciaInicio()).isEqualTo(LocalDate.of(2026, 3, 1));
		assertThat(criada.competenciaFim()).isNull();
		assertThat(criada.categoriaNome()).isEqualTo("Aluguel");
		assertThat(criada.valor()).isEqualByComparingTo("1500.00");
		assertThat(recorrentes.listar(null)).extracting(DespesaRecorrenteResponse::id).containsExactly(criada.id());
		assertThat(recorrentes.buscar(criada.id()).descricao()).isEqualTo("Aluguel do salão");

		DespesaRecorrenteResponse atualizada = recorrentes.atualizar(criada.id(),
				new DespesaRecorrenteRequest("  Aluguel novo ", bd("1600.00"), despesaAna, 12, 3, LocalDate.of(2026, 3, 1),
						LocalDate.of(2026, 12, 31)));
		assertThat(atualizada.descricao()).isEqualTo("Aluguel novo");
		assertThat(atualizada.antecedenciaDias()).isEqualTo(3);
		assertThat(atualizada.competenciaFim()).isEqualTo(LocalDate.of(2026, 12, 1));

		DespesaRecorrenteResponse desativada = recorrentes.desativar(criada.id());
		assertThat(desativada.ativa()).isFalse();
		assertThat(desativada.dataDesativacao()).isNotNull();
		assertThat(recorrentes.listar(true)).isEmpty();
		assertThat(recorrentes.listar(false)).hasSize(1);
		assertThatThrownBy(() -> recorrentes.desativar(criada.id())).isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> recorrentes.atualizar(criada.id(), pedido("10.00", 5, null, JAN, null)))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM despesa_recorrente", Long.class)).isEqualTo(1);
	}

	@Test
	void categoriaPrecisaSerDaUsuariaAtivaEDoTipoDespesa() {
		assertThatThrownBy(() -> recorrentes.criar(new DespesaRecorrenteRequest("x", bd("10.00"), receitaAna, 10, null,
				JAN, null))).isInstanceOf(LancamentoInvalidoException.class);
		Long inativa = categoria(ana, "Antiga despesa", "DESPESA", false);
		assertThatThrownBy(() -> recorrentes.criar(new DespesaRecorrenteRequest("x", bd("10.00"), inativa, 10, null,
				JAN, null))).isInstanceOf(LancamentoInvalidoException.class);
		Long daBia = categoria(bia, "Aluguel", "DESPESA", true);
		assertThatThrownBy(() -> recorrentes.criar(new DespesaRecorrenteRequest("x", bd("10.00"), daBia, 10, null,
				JAN, null))).isInstanceOf(CategoriaNaoEncontradaException.class);
		assertThatThrownBy(() -> recorrentes.criar(new DespesaRecorrenteRequest("x", bd("10.00"), Long.MAX_VALUE, 10,
				null, JAN, null))).isInstanceOf(CategoriaNaoEncontradaException.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM despesa_recorrente", Long.class)).isZero();
	}

	@Test
	void periodoSemNenhumVencimentoOuInvertidoEhRejeitado() {
		assertThatThrownBy(() -> criar("10.00", 10, null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 2, 1)))
				.isInstanceOf(LancamentoInvalidoException.class);
		// de 11/03 a 20/03 com vencimento no dia 10: nenhum vencimento no período
		assertThatThrownBy(() -> criar("10.00", 10, null, LocalDate.of(2026, 3, 11), LocalDate.of(2026, 3, 20)))
				.isInstanceOf(LancamentoInvalidoException.class);
	}

	@Test
	void usuariaSoAcessaAsPropriasRecorrencias() {
		DespesaRecorrenteResponse daAna = criar("100.00", 10, null, JAN, null);
		autenticarComo(bia);

		assertThat(recorrentes.listar(null)).isEmpty();
		assertThatThrownBy(() -> recorrentes.buscar(daAna.id())).isInstanceOf(DespesaRecorrenteNaoEncontradaException.class);
		assertThatThrownBy(() -> recorrentes.atualizar(daAna.id(), pedido("1.00", 5, null, JAN, null)))
				.isInstanceOf(DespesaRecorrenteNaoEncontradaException.class);
		assertThatThrownBy(() -> recorrentes.desativar(daAna.id()))
				.isInstanceOf(DespesaRecorrenteNaoEncontradaException.class);
		assertThatThrownBy(() -> recorrentes.buscar(0L)).isInstanceOf(DespesaRecorrenteNaoEncontradaException.class);

		autenticarComo(ana);
		assertThat(recorrentes.buscar(daAna.id()).ativa()).isTrue();
	}

	// ------------------------------------------------------------------ backfill limitado e retomável

	private GeradorDespesasRecorrentes geradorComLimite(int limite) {
		return new GeradorDespesasRecorrentes(repositorio, gravador, new RecorrenciaProperties(limite), clock);
	}

	private List<LocalDate> todasAsCompetencias() {
		return jdbc.queryForList("SELECT competencia FROM lancamento_financeiro WHERE despesa_recorrente_id IS NOT NULL "
				+ "ORDER BY competencia, despesa_recorrente_id", java.sql.Date.class).stream()
				.map(java.sql.Date::toLocalDate).toList();
	}

	private long duplicadas() {
		return jdbc.queryForObject("""
				SELECT count(*) FROM (SELECT despesa_recorrente_id, competencia FROM lancamento_financeiro
				WHERE despesa_recorrente_id IS NOT NULL GROUP BY 1, 2 HAVING count(*) > 1) d""", Long.class);
	}

	@Test
	void abaixoDoLimiteGeraTodasAsOcorrenciasDevidas() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);

		assertThat(geradorComLimite(10).executar(LocalDate.of(2026, 4, 20))).isEqualTo(4);
		assertThat(geradorComLimite(4).executar(LocalDate.of(2026, 4, 20))).isZero();
		assertThat(competencias(r.id())).hasSize(4);
	}

	@Test
	void acimaDoLimiteGeraSoOMaximoEAExecucaoSeguinteRetomaDeOndeParou() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		LocalDate hoje = LocalDate.of(2026, 12, 31); // 12 competências devidas
		GeradorDespesasRecorrentes limitado = geradorComLimite(5);

		assertThat(limitado.executar(hoje)).isEqualTo(5);
		assertThat(competencias(r.id())).hasSize(5).first().isEqualTo(JAN);

		assertThat(limitado.executar(hoje)).isEqualTo(5);
		assertThat(limitado.executar(hoje)).isEqualTo(2);
		assertThat(limitado.executar(hoje)).isZero();

		// Nenhuma competência perdida nem repetida, cada uma com seu histórico
		assertThat(competencias(r.id())).containsExactlyElementsOf(
				java.util.stream.IntStream.rangeClosed(1, 12).mapToObj(m -> LocalDate.of(2026, m, 1)).toList());
		assertThat(duplicadas()).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico", Long.class)).isEqualTo(12);
	}

	@Test
	void competenciasMaisAntigasSaoProcessadasPrimeiroComDesempatePeloId() {
		DespesaRecorrenteResponse a = criar("100.00", 10, null, JAN, null);
		DespesaRecorrenteResponse b = criar("50.00", 10, null, LocalDate.of(2026, 3, 1), null);
		GeradorDespesasRecorrentes limitado = geradorComLimite(4);

		limitado.executar(LocalDate.of(2026, 6, 30));

		// jan(a), fev(a), mar(a), mar(b): a vem antes de b na mesma competência
		assertThat(todasAsCompetencias()).containsExactly(JAN, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1),
				LocalDate.of(2026, 3, 1));
		assertThat(competencias(a.id())).hasSize(3);
		assertThat(competencias(b.id())).containsExactly(LocalDate.of(2026, 3, 1));

		limitado.executar(LocalDate.of(2026, 6, 30));
		assertThat(todasAsCompetencias()).hasSize(8).startsWith(JAN, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1),
				LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 1));
	}

	@Test
	void ocorrenciaImpossivelDeGerarNaoConsomeOLimiteNemTravaAsDemais() {
		DespesaRecorrenteResponse semCategoria = criar("100.00", 10, null, JAN, null);
		jdbc.update("UPDATE categoria_financeira SET ativa = false WHERE id = ?", despesaAna);
		Long outra = categoria(ana, "Energia", "DESPESA", true);
		DespesaRecorrenteResponse valida = recorrentes.criar(new DespesaRecorrenteRequest("Luz", bd("80.00"), outra, 10,
				null, LocalDate.of(2026, 3, 1), null));

		assertThat(geradorComLimite(2).executar(LocalDate.of(2026, 6, 30))).isEqualTo(2);

		assertThat(geradas(semCategoria.id())).isEmpty();
		assertThat(competencias(valida.id())).containsExactly(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 1));
	}

	@Test
	void execucoesConcorrentesRespeitamOLimiteENaoDuplicam() throws Exception {
		criar("100.00", 10, null, JAN, null);
		recorrentes.criar(new DespesaRecorrenteRequest("Internet", bd("90.00"), despesaAna, 20, 0, JAN, null));
		GeradorDespesasRecorrentes limitado = geradorComLimite(5);
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Integer>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(executor.submit(() -> {
				largada.await();
				return limitado.executar(LocalDate.of(2026, 12, 31));
			}));
		}
		largada.countDown();

		int total = 0;
		for (Future<Integer> futuro : futuros) {
			int geradas = aguardar(futuro);
			assertThat(geradas).isLessThanOrEqualTo(5);
			total += geradas;
		}
		assertThat(total).isEqualTo(todasAsCompetencias().size()).isLessThanOrEqualTo(24);
		assertThat(duplicadas()).isZero();

		// O que sobrou é retomado: ao final são 12 competências para cada uma das duas recorrências
		while (limitado.executar(LocalDate.of(2026, 12, 31)) > 0) {
			// continua até esgotar
		}
		assertThat(todasAsCompetencias()).hasSize(24);
		assertThat(duplicadas()).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico", Long.class)).isEqualTo(24);
	}

	@Test
	void backlogGrandeELidoEmPaginasLimitadasESemPassarDoLimite() {
		criar("100.00", 10, null, LocalDate.of(2000, 1, 1), null); // 324 devidas em 31/12/2026
		List<Integer> tamanhos = new ArrayList<>();
		DespesaRecorrenteRepository espiao = (DespesaRecorrenteRepository) java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[] { DespesaRecorrenteRepository.class }, (proxy, metodo, args) -> {
					try {
						Object resultado = metodo.invoke(repositorio, args);
						if (metodo.getName().equals("proximasOcorrenciasDevidas")) {
							tamanhos.add(((List<?>) resultado).size());
						}
						return resultado;
					}
					catch (java.lang.reflect.InvocationTargetException ex) {
						throw ex.getCause();
					}
				});
		GeradorDespesasRecorrentes padrao = new GeradorDespesasRecorrentes(espiao, gravador,
				new RecorrenciaProperties(250), clock);

		assertThat(padrao.executar(LocalDate.of(2026, 12, 31))).isEqualTo(250);

		assertThat(tamanhos).containsExactly(100, 100, 50); // nunca mais que uma página por vez
		assertThat(todasAsCompetencias()).hasSize(250).first().isEqualTo(LocalDate.of(2000, 1, 1));
		assertThat(geradorComLimite(250).executar(LocalDate.of(2026, 12, 31))).isEqualTo(74);
		assertThat(duplicadas()).isZero();
	}

	@Test
	void limitePadraoEhDuzentosEPrecisaSerPositivo() {
		assertThat(configurado.maxOcorrenciasPorExecucao()).isEqualTo(200);
		jakarta.validation.Validator validador = jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator();
		assertThat(validador.validate(new RecorrenciaProperties(1))).isEmpty();
		assertThat(validador.validate(new RecorrenciaProperties(0))).hasSize(1);
		assertThat(validador.validate(new RecorrenciaProperties(-5))).hasSize(1);
	}

	// ------------------------------------------------------------------ geração

	@Test
	void geraNoDiaDaAntecedenciaPadraoComInstantaneoDaRecorrencia() {
		DespesaRecorrenteResponse r = criar("1500.00", 10, null, LocalDate.of(2026, 3, 1), null);

		assertThat(gerador.executar(LocalDate.of(2026, 3, 4))).isZero();
		assertThat(gerador.executar(LocalDate.of(2026, 3, 5))).isEqualTo(1);

		Map<String, Object> l = geradas(r.id()).get(0);
		assertThat(l).containsEntry("status", "PENDENTE").containsEntry("descricao", "Aluguel do salão")
				.containsEntry("categoria_id", despesaAna).containsEntry("usuario_id", ana.getId());
		assertThat(((java.sql.Date) l.get("competencia")).toLocalDate()).isEqualTo(LocalDate.of(2026, 3, 1));
		assertThat(((java.sql.Date) l.get("data_vencimento")).toLocalDate()).isEqualTo(LocalDate.of(2026, 3, 10));
		assertThat((BigDecimal) l.get("valor")).isEqualByComparingTo("1500.00");
		Long id = (Long) l.get("id");
		assertThat(jdbc.queryForList("SELECT tipo_evento, status_anterior, status_novo, origem "
				+ "FROM lancamento_status_historico WHERE lancamento_id = ?", id)).singleElement()
				.satisfies(h -> assertThat(h).containsEntry("tipo_evento", "CRIACAO")
						.containsEntry("status_novo", "PENDENTE").containsEntry("origem", "GERACAO_RECORRENCIA"));
		assertThat(service.buscar(id).despesaRecorrenteId()).isEqualTo(r.id());
	}

	@Test
	void antecedenciaPersonalizadaAntecipaAGeracaoInclusiveParaOMesAnterior() {
		DespesaRecorrenteResponse r = criar("100.00", 10, 12, LocalDate.of(2026, 3, 1), null);
		DespesaRecorrenteResponse noDia = recorrentes.criar(new DespesaRecorrenteRequest("Internet", bd("90.00"),
				despesaAna, 20, 0, LocalDate.of(2026, 3, 1), null));

		assertThat(gerador.executar(LocalDate.of(2026, 2, 25))).isZero(); // 10/03 - 12 dias = 26/02
		assertThat(gerador.executar(LocalDate.of(2026, 2, 26))).isEqualTo(1);
		assertThat(competencias(r.id())).containsExactly(LocalDate.of(2026, 3, 1));
		assertThat(geradas(noDia.id())).isEmpty();
		assertThat(gerador.executar(LocalDate.of(2026, 3, 19))).isZero();
		assertThat(gerador.executar(LocalDate.of(2026, 3, 20))).isEqualTo(1); // antecedência zero: no vencimento
	}

	@Test
	void recuperaTodasAsOcorrenciasDevidasAposJanelasPerdidas() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);

		assertThat(gerador.executar(LocalDate.of(2026, 4, 20))).isEqualTo(4); // jan, fev, mar e abr
		assertThat(competencias(r.id())).containsExactly(JAN, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1),
				LocalDate.of(2026, 4, 1));
		assertThat(geradas(r.id())).extracting(l -> l.get("status")).containsOnly("PENDENTE");
		assertThat(gerador.executar(LocalDate.of(2026, 4, 21))).isZero();
		assertThat(gerador.executar(LocalDate.of(2026, 5, 5))).isEqualTo(1);
	}

	@Test
	void naoGeraAntesDoInicioNemDepoisDoFim() {
		// Início em 15/03 com vencimento dia 10: a primeira competência é abril
		DespesaRecorrenteResponse tarde = criar("100.00", 10, null, LocalDate.of(2026, 3, 15), null);
		// Início no próprio dia do vencimento inclui a competência de março
		DespesaRecorrenteResponse noDia = recorrentes.criar(new DespesaRecorrenteRequest("Seguro", bd("50.00"),
				despesaAna, 10, null, LocalDate.of(2026, 3, 10), null));
		// Fim em 05/03 com vencimento dia 10: a última competência é fevereiro
		DespesaRecorrenteResponse comFim = recorrentes.criar(new DespesaRecorrenteRequest("Curso", bd("70.00"),
				despesaAna, 10, null, JAN, LocalDate.of(2026, 3, 5)));

		gerador.executar(LocalDate.of(2026, 3, 30));
		assertThat(competencias(tarde.id())).isEmpty();
		assertThat(competencias(noDia.id())).containsExactly(LocalDate.of(2026, 3, 1));

		gerador.executar(LocalDate.of(2026, 12, 31));
		assertThat(competencias(tarde.id())).hasSize(9).first().isEqualTo(LocalDate.of(2026, 4, 1));
		assertThat(competencias(comFim.id())).containsExactly(JAN, LocalDate.of(2026, 2, 1));
	}

	@Test
	void naoGeraParaRecorrenciaInativaNemParaCategoriaInativa() {
		DespesaRecorrenteResponse inativa = criar("100.00", 10, null, JAN, null);
		recorrentes.desativar(inativa.id());
		Long outraCategoria = categoria(ana, "Energia", "DESPESA", true);
		DespesaRecorrenteResponse semCategoria = recorrentes.criar(new DespesaRecorrenteRequest("Luz", bd("80.00"),
				outraCategoria, 10, null, JAN, null));
		jdbc.update("UPDATE categoria_financeira SET ativa = false WHERE id = ?", outraCategoria);

		assertThat(gerador.executar(LocalDate.of(2026, 6, 1))).isZero();

		assertThat(geradas(inativa.id())).isEmpty();
		assertThat(geradas(semCategoria.id())).isEmpty();
	}

	@Test
	void alterarARecorrenciaNaoMudaOsLancamentosJaGeradosEAsProximasUsamAConfiguracaoNova() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		gerador.executar(LocalDate.of(2026, 2, 20)); // jan e fev
		List<Map<String, Object>> antes = geradas(r.id());

		recorrentes.atualizar(r.id(), new DespesaRecorrenteRequest("Aluguel reajustado", bd("200.00"), despesaAna, 15,
				2, JAN, null));

		assertThat(geradas(r.id())).isEqualTo(antes);
		gerador.executar(LocalDate.of(2026, 3, 20));
		Map<String, Object> marco = geradas(r.id()).get(2);
		assertThat((BigDecimal) marco.get("valor")).isEqualByComparingTo("200.00");
		assertThat(marco.get("descricao")).isEqualTo("Aluguel reajustado");
		assertThat(((java.sql.Date) marco.get("data_vencimento")).toLocalDate()).isEqualTo(LocalDate.of(2026, 3, 15));
	}

	@Test
	void alteracaoNaoPodeDeixarDeCobrirCompetenciasJaGeradas() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		gerador.executar(LocalDate.of(2026, 3, 20)); // jan, fev, mar

		assertThatThrownBy(() -> recorrentes.atualizar(r.id(),
				pedido("100.00", 10, null, LocalDate.of(2026, 2, 1), null)))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> recorrentes.atualizar(r.id(),
				pedido("100.00", 10, null, JAN, LocalDate.of(2026, 2, 28))))
				.isInstanceOf(LancamentoConflitoException.class);

		DespesaRecorrenteResponse ok = recorrentes.atualizar(r.id(),
				pedido("100.00", 10, null, JAN, LocalDate.of(2026, 3, 31)));
		assertThat(ok.competenciaFim()).isEqualTo(LocalDate.of(2026, 3, 1));
		assertThat(competencias(r.id())).hasSize(3);
	}

	@Test
	void desativarNaoCancelaOsLancamentosPendentesJaGerados() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		gerador.executar(LocalDate.of(2026, 2, 20));

		recorrentes.desativar(r.id());

		assertThat(geradas(r.id())).hasSize(2).extracting(l -> l.get("status")).containsOnly("PENDENTE");
		assertThat(gerador.executar(LocalDate.of(2026, 9, 1))).isZero();
	}

	@Test
	void execucoesRepetidasNaoDuplicamEGravadorToleraConflito() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);

		assertThat(gerador.executar(LocalDate.of(2026, 3, 20))).isEqualTo(3);
		assertThat(gerador.executar(LocalDate.of(2026, 3, 20))).isZero();
		assertThat(gerador.executar(LocalDate.of(2026, 3, 20))).isZero();
		// Chamada direta para uma competência já gravada: sem exceção, sem duplicidade
		assertThat(gravador.gravar(r.id(), JAN, LocalDate.of(2026, 3, 20))).isFalse();

		assertThat(geradas(r.id())).hasSize(3);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico", Long.class)).isEqualTo(3);
	}

	@Test
	void execucoesConcorrentesGeramCadaCompetenciaUmaUnicaVez() throws Exception {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		DespesaRecorrenteResponse outra = recorrentes.criar(new DespesaRecorrenteRequest("Internet", bd("90.00"),
				despesaAna, 20, 0, JAN, null));
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Integer>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(executor.submit(() -> {
				largada.await();
				return gerador.executar(LocalDate.of(2026, 6, 25));
			}));
		}
		largada.countDown();

		int total = 0;
		for (Future<Integer> futuro : futuros) {
			total += aguardar(futuro);
		}
		assertThat(total).isEqualTo(12); // 6 competências para cada uma das duas recorrências
		assertThat(geradas(r.id())).hasSize(6);
		assertThat(geradas(outra.id())).hasSize(6);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM (SELECT despesa_recorrente_id, competencia FROM lancamento_financeiro
				WHERE despesa_recorrente_id IS NOT NULL GROUP BY 1, 2 HAVING count(*) > 1) d""", Long.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico", Long.class)).isEqualTo(12);
	}

	@Test
	void lancamentosGeradosSaoEditadosECanceladosIndependentementeSemSerRegerados() {
		DespesaRecorrenteResponse r = criar("100.00", 10, null, JAN, null);
		gerador.executar(LocalDate.of(2026, 2, 20));
		Long janeiro = (Long) geradas(r.id()).get(0).get("id");
		Long fevereiro = (Long) geradas(r.id()).get(1).get("id");

		var editado = service.editar(janeiro, new LancamentoEdicaoRequest("Aluguel de janeiro", bd("120.00"),
				LocalDate.of(2026, 1, 12), despesaAna, "ajuste", null, null, null));
		service.cancelar(fevereiro, null);

		assertThat(editado.valor()).isEqualByComparingTo("120.00");
		assertThat(statusNoBanco(janeiro)).isEqualTo("PENDENTE");
		assertThat(statusNoBanco(fevereiro)).isEqualTo("CANCELADO");
		assertThat(recorrentes.buscar(r.id()).valor()).isEqualByComparingTo("100.00");
		// A competência cancelada continua ocupada: não é gerada de novo
		assertThat(gerador.executar(LocalDate.of(2026, 2, 21))).isZero();
		assertThat(geradas(r.id())).hasSize(2);
	}

	@Test
	void geracaoPertenceAUsuariaDaRecorrenciaSemDependerDaAutenticacao() {
		DespesaRecorrenteResponse daAna = criar("100.00", 10, null, JAN, null);
		autenticarComo(bia);
		Long categoriaBia = categoria(bia, "Aluguel", "DESPESA", true);
		DespesaRecorrenteResponse daBia = recorrentes.criar(new DespesaRecorrenteRequest("Sala", bd("55.00"),
				categoriaBia, 10, null, JAN, null));
		org.springframework.security.core.context.SecurityContextHolder.clearContext();

		gerador.executar(LocalDate.of(2026, 1, 20));

		assertThat(geradas(daAna.id())).singleElement().satisfies(l -> assertThat(l.get("usuario_id")).isEqualTo(ana.getId()));
		assertThat(geradas(daBia.id())).singleElement().satisfies(l -> {
			assertThat(l.get("usuario_id")).isEqualTo(bia.getId());
			assertThat(l.get("categoria_id")).isEqualTo(categoriaBia);
		});
	}
}
