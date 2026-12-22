package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.belagest.BelaGest.financeiro.integracao.ConsultaAgendamento;
import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;
import com.belagest.BelaGest.financeiro.integracao.ResumoAgendamento;
import com.belagest.BelaGest.financeiro.integracao.SituacaoAgendamento;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoPrecoAbaixoDoRecebidoException;
import com.belagest.BelaGest.servico.ServicoService;
import com.belagest.BelaGest.servico.dto.ServicoRequest;

/**
 * Proteção do saldo: o total de um agendamento (por edição ou por mudança de preço do serviço)
 * nunca pode ficar abaixo do valor líquido já recebido. PostgreSQL real, sem mocks.
 */
class AgendamentoSaldoRecebidoIT extends SaldoITBase {

	@Autowired
	private RecebimentosAgendamento recebimentos;

	@Autowired
	private ConsultaAgendamento consulta;

	@Autowired
	private ServicoService servicoService;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private Servico a; // 100.00
	private Servico b; // 50.00
	private Long agendamento; // a + b = 150.00

	@BeforeEach
	void prepararAgendamento() {
		a = criarServico(ana, "A", "100.00", 60);
		b = criarServico(ana, "B", "50.00", 30);
		agendamento = service.criar(comando(clienteAna, em(30, 10, 0), a, b)).id();
	}

	private BigDecimal liquido(Long usuarioId, Long agendamentoId) {
		return new TransactionTemplate(transactionManager)
				.execute(status -> recebimentos.valorLiquidoRecebido(usuarioId, agendamentoId));
	}

	private AgendamentoResultado reduzirParaApenasA() {
		return service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0), a));
	}

	private void assertNadaMudou() {
		AgendamentoResultado atual = service.buscar(agendamento);
		assertThat(atual.servicos()).extracting(AgendamentoResultado.ItemServico::servicoId)
				.containsExactlyInAnyOrder(a.getId(), b.getId());
		assertThat(atual.precoTotal()).isEqualByComparingTo("150.00");
		assertThat(atual.observacoes()).isNull();
	}

	// ------------------------------------------------------------------ valor líquido recebido

	@Test
	void liquidoEhZeroQuandoNaoHaLancamentos() {
		assertThat(liquido(ana.getId(), agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void liquidoSomaReceitasPagasEDescontaEstornosPagos() {
		Long primeira = receitaPaga(agendamento, "100.00");
		receitaPaga(agendamento, "30.50");
		estorno(primeira, "20.00");
		estorno(primeira, "10.25");

		assertThat(liquido(ana.getId(), agendamento)).isEqualByComparingTo("100.25");
	}

	@Test
	void liquidoIgnoraReceitasPendentesECanceladas() {
		receitaPaga(agendamento, "40.00");
		receitaPendente(agendamento, "500.00");
		receitaCancelada(agendamento, "700.00");

		assertThat(liquido(ana.getId(), agendamento)).isEqualByComparingTo("40.00");
	}

	@Test
	void liquidoNaoMisturaAgendamentosNemUsuarias() {
		Long outro = service.criar(comando(clienteAna, em(31, 10, 0), a)).id();
		Long pagoDoOutro = receitaPaga(outro, "80.00");
		estorno(pagoDoOutro, "30.00");
		receitaPaga(agendamento, "60.00");

		assertThat(liquido(ana.getId(), agendamento)).isEqualByComparingTo("60.00");
		assertThat(liquido(ana.getId(), outro)).isEqualByComparingTo("50.00");
		// A mesma consulta feita em nome de outra usuária não enxerga os valores
		assertThat(liquido(bia.getId(), agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void receitaCompensatoriaPagaContaComoReceita() {
		Long paga = receitaPaga(agendamento, "100.00");
		Long estorno = estorno(paga, "100.00");
		receitaCompensatoria(agendamento, estorno, "100.00");

		assertThat(liquido(ana.getId(), agendamento)).isEqualByComparingTo("100.00");
	}

	// ------------------------------------------------------------------ contrato de consulta

	@Test
	void consultaDeAgendamentoDevolveTotalEmSituacaoRestritosAUsuaria() {
		ResumoAgendamento resumo = consulta.resumir(ana.getId(), agendamento).orElseThrow();
		assertThat(resumo.id()).isEqualTo(agendamento);
		assertThat(resumo.total()).isEqualByComparingTo("150.00");
		assertThat(resumo.situacao()).isEqualTo(SituacaoAgendamento.AGENDADO);

		service.confirmar(agendamento);
		assertThat(consulta.resumir(ana.getId(), agendamento).orElseThrow().situacao())
				.isEqualTo(SituacaoAgendamento.CONFIRMADO);
		service.concluir(agendamento);
		assertThat(consulta.resumir(ana.getId(), agendamento).orElseThrow().situacao())
				.isEqualTo(SituacaoAgendamento.CONCLUIDO);

		assertThat(consulta.resumir(bia.getId(), agendamento)).isEmpty();
		assertThat(consulta.resumir(ana.getId(), Long.MAX_VALUE)).isEmpty();
	}

	@Test
	void consultaUsaOsPrecosAplicadosENaoOPrecoAtualDoServico() {
		jdbc.update("UPDATE servico SET preco = 999.00 WHERE id = ?", a.getId());

		assertThat(consulta.resumir(ana.getId(), agendamento).orElseThrow().total()).isEqualByComparingTo("150.00");
	}

	@Test
	void consultaDeAgendamentoCanceladoInformaASituacao() {
		service.cancelar(agendamento, null, java.util.UUID.randomUUID());

		assertThat(consulta.resumir(ana.getId(), agendamento).orElseThrow().situacao())
				.isEqualTo(SituacaoAgendamento.CANCELADO);
	}

	// ------------------------------------------------------------------ edição do agendamento

	@Test
	void semPagamentosOTotalPodeSerReduzido() {
		assertThat(reduzirParaApenasA().precoTotal()).isEqualByComparingTo("100.00");
	}

	@Test
	void recebidoMenorQueONovoTotalPermiteAEdicao() {
		receitaPaga(agendamento, "60.00");

		assertThat(reduzirParaApenasA().precoTotal()).isEqualByComparingTo("100.00");
	}

	@Test
	void recebidoIgualAoNovoTotalPermiteAEdicao() {
		receitaPaga(agendamento, "100.00");

		assertThat(reduzirParaApenasA().precoTotal()).isEqualByComparingTo("100.00");
	}

	@Test
	void recebidoMaiorQueONovoTotalRejeitaSemAlterarNada() {
		receitaPaga(agendamento, "120.00");
		AgendamentoComando pedido = new AgendamentoComando(clienteAna.getId(), em(30, 10, 0),
				List.of(a.getId()), "nova observação");

		assertThatThrownBy(() -> service.atualizar(agendamento, pedido))
				.isInstanceOf(AgendamentoTotalAbaixoDoRecebidoException.class)
				.hasMessageContaining("100.00").hasMessageContaining("120.00");

		assertNadaMudou();
	}

	@Test
	void estornosReduzemOLiquidoEPermitemReduzirOTotal() {
		Long paga = receitaPaga(agendamento, "120.00");

		// Sem estorno: líquido 120 > novo total 100
		assertThatThrownBy(this::reduzirParaApenasA).isInstanceOf(AgendamentoTotalAbaixoDoRecebidoException.class);

		estorno(paga, "10.00"); // líquido 110: ainda acima
		assertThatThrownBy(this::reduzirParaApenasA).isInstanceOf(AgendamentoTotalAbaixoDoRecebidoException.class);
		assertNadaMudou();

		estorno(paga, "20.00"); // líquido 90: abaixo do novo total
		assertThat(reduzirParaApenasA().precoTotal()).isEqualByComparingTo("100.00");
	}

	@Test
	void pendentesECanceladosNaoImpedemAEdicao() {
		receitaPendente(agendamento, "500.00");
		receitaCancelada(agendamento, "500.00");

		assertThat(reduzirParaApenasA().precoTotal()).isEqualByComparingTo("100.00");
	}

	@Test
	void adicionarServicoQueAumentaOTotalSempreEPermitido() {
		receitaPaga(agendamento, "150.00");
		Servico c = criarServico(ana, "C", "20.00", 30);

		assertThat(service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0), a, b, c)).precoTotal())
				.isEqualByComparingTo("170.00");
	}

	@Test
	void servicoMantidoPreservaOPrecoAplicadoMesmoSeOPrecoAtualMudou() {
		jdbc.update("UPDATE servico SET preco = 10.00 WHERE id = ?", a.getId());
		receitaPaga(agendamento, "150.00");

		// Total = 100 (aplicado de A) + 50 (aplicado de B); o preço atual de A (10) não conta
		assertThat(service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0), a, b)).precoTotal())
				.isEqualByComparingTo("150.00");
	}

	@Test
	void validacoesExistentesContinuamPrevalecendo() {
		Long paga = receitaPaga(agendamento, "100.00");

		assertThatThrownBy(() -> service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0))))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> service.atualizar(Long.MAX_VALUE, comando(clienteAna, em(30, 10, 0), a)))
				.isInstanceOf(AgendamentoNaoEncontradoException.class);
		estorno(paga, "100.00"); // o cancelamento exige que todo o valor recebido tenha sido estornado
		service.cancelar(agendamento, null, java.util.UUID.randomUUID());
		assertThatThrownBy(this::reduzirParaApenasA).isInstanceOf(AgendamentoNaoEditavelException.class);
	}

	// ------------------------------------------------------------------ mudança de preço do serviço

	private ServicoRequest preco(Servico servico, String valor) {
		return new ServicoRequest(servico.getNome(), null, new BigDecimal(valor), servico.getDuracaoMinutos());
	}

	private Long agendar(Servico servico, int dia) {
		return service.criar(comando(clienteAna, em(dia, 10, 0), servico)).id();
	}

	private BigDecimal precoAplicado(Long agendamentoId, Servico servico) {
		return (BigDecimal) item(agendamentoId, servico.getId()).get("preco_aplicado");
	}

	private BigDecimal precoDoServico(Servico servico) {
		return jdbc.queryForObject("SELECT preco FROM servico WHERE id = ?", BigDecimal.class, servico.getId());
	}

	@Test
	void reducaoDePrecoAcimaDoRecebidoEPermitida() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long id = agendar(unico, 40);
		receitaPaga(id, "70.00");

		servicoService.atualizar(unico.getId(), preco(unico, "70.00"));

		assertThat(precoAplicado(id, unico)).isEqualByComparingTo("70.00");
		assertThat(precoDoServico(unico)).isEqualByComparingTo("70.00");
	}

	@Test
	void reducaoDePrecoAbaixoDoRecebidoEhRejeitadaSemAlterarNada() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long id = agendar(unico, 40);
		receitaPaga(id, "80.00");

		assertThatThrownBy(() -> servicoService.atualizar(unico.getId(),
				new ServicoRequest("Novo nome", "nova", new BigDecimal("70.00"), 45)))
				.isInstanceOfSatisfying(ServicoPrecoAbaixoDoRecebidoException.class,
						ex -> assertThat(ex.getAgendamentoIds()).containsExactly(id));

		assertThat(precoAplicado(id, unico)).isEqualByComparingTo("100.00");
		assertThat(item(id, unico.getId()).get("duracao_aplicada")).isEqualTo(60);
		var linha = jdbc.queryForMap("SELECT nome, descricao, preco, duracao_minutos FROM servico WHERE id = ?",
				unico.getId());
		assertThat(linha.get("nome")).isEqualTo("Unico");
		assertThat(linha.get("descricao")).isNull();
		assertThat((BigDecimal) linha.get("preco")).isEqualByComparingTo("100.00");
		assertThat(linha.get("duracao_minutos")).isEqualTo(60);
	}

	@Test
	void precoIgualAoRecebidoEPermitido() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long id = agendar(unico, 40);
		receitaPaga(id, "70.00");

		servicoService.atualizar(unico.getId(), preco(unico, "70.00"));

		assertThat(precoAplicado(id, unico)).isEqualByComparingTo("70.00");
	}

	@Test
	void umAgendamentoQueViolaDesfazTodaAOperacao() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long folgado = agendar(unico, 40);
		Long violador = agendar(unico, 41);
		Long semPagamento = agendar(unico, 42);
		receitaPaga(folgado, "30.00");
		receitaPaga(violador, "90.00");

		assertThatThrownBy(() -> servicoService.atualizar(unico.getId(), preco(unico, "50.00")))
				.isInstanceOfSatisfying(ServicoPrecoAbaixoDoRecebidoException.class,
						ex -> assertThat(ex.getAgendamentoIds()).containsExactly(violador));

		for (Long id : List.of(folgado, violador, semPagamento)) {
			assertThat(precoAplicado(id, unico)).as("agendamento " + id).isEqualByComparingTo("100.00");
		}
		assertThat(precoDoServico(unico)).isEqualByComparingTo("100.00");
	}

	@Test
	void todosOsAgendamentosViolantesSaoInformados() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long um = agendar(unico, 40);
		Long dois = agendar(unico, 41);
		receitaPaga(um, "90.00");
		receitaPaga(dois, "95.00");

		assertThatThrownBy(() -> servicoService.atualizar(unico.getId(), preco(unico, "50.00")))
				.isInstanceOfSatisfying(ServicoPrecoAbaixoDoRecebidoException.class,
						ex -> assertThat(ex.getAgendamentoIds()).containsExactly(um, dois));
	}

	@Test
	void concluidosECanceladosMantemOSnapshotMesmoComRecebidoMaiorQueONovoPreco() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long ativo = agendar(unico, 40);
		Long concluido = agendar(unico, 41);
		service.confirmar(concluido);
		service.concluir(concluido);
		receitaPaga(concluido, "100.00");
		Long cancelado = agendar(unico, 42);
		service.cancelar(cancelado, null, java.util.UUID.randomUUID());

		servicoService.atualizar(unico.getId(), preco(unico, "50.00"));

		assertThat(precoAplicado(ativo, unico)).isEqualByComparingTo("50.00");
		assertThat(precoAplicado(concluido, unico)).isEqualByComparingTo("100.00");
		assertThat(precoAplicado(cancelado, unico)).isEqualByComparingTo("100.00");
	}

	@Test
	void totalDeAgendamentoComVariosServicosConsideraOsDemaisItens() {
		Long id = agendamento; // A (100) + B (50)
		receitaPaga(id, "140.00");

		// A passa a 80: total 130 < 140
		assertThatThrownBy(() -> servicoService.atualizar(a.getId(), preco(a, "80.00")))
				.isInstanceOf(ServicoPrecoAbaixoDoRecebidoException.class);
		assertThat(precoAplicado(id, a)).isEqualByComparingTo("100.00");

		jdbc.update("UPDATE lancamento_financeiro SET valor = 130.00 WHERE agendamento_id = ?", id);
		servicoService.atualizar(a.getId(), preco(a, "80.00"));

		assertThat(precoAplicado(id, a)).isEqualByComparingTo("80.00");
		assertThat(precoAplicado(id, b)).isEqualByComparingTo("50.00");
	}

	@Test
	void estornosEPendentesTambemSeAplicamNaMudancaDePreco() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long id = agendar(unico, 40);
		Long paga = receitaPaga(id, "100.00");
		receitaPendente(id, "900.00");

		assertThatThrownBy(() -> servicoService.atualizar(unico.getId(), preco(unico, "60.00")))
				.isInstanceOf(ServicoPrecoAbaixoDoRecebidoException.class);

		estorno(paga, "40.00"); // líquido 60: permitido
		servicoService.atualizar(unico.getId(), preco(unico, "60.00"));

		assertThat(precoAplicado(id, unico)).isEqualByComparingTo("60.00");
	}

	@Test
	void mudancaApenasDeDuracaoNaoEhBloqueadaPeloRecebido() {
		Servico unico = criarServico(ana, "Unico", "100.00", 60);
		Long id = agendar(unico, 40);
		receitaPaga(id, "100.00");

		servicoService.atualizar(unico.getId(),
				new ServicoRequest("Unico", null, new BigDecimal("100.00"), 90));

		assertThat(item(id, unico.getId()).get("duracao_aplicada")).isEqualTo(90);
	}
}
