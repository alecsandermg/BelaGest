package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.belagest.BelaGest.agendamento.AgendamentoCancelamentoComando;
import com.belagest.BelaGest.agendamento.AgendamentoCancelamentoResultado;
import com.belagest.BelaGest.agendamento.AgendamentoComValorRecebidoException;
import com.belagest.BelaGest.agendamento.AgendamentoInvalidoException;
import com.belagest.BelaGest.agendamento.AgendamentoNaoEncontradoException;
import com.belagest.BelaGest.agendamento.AgendamentoResultado;
import com.belagest.BelaGest.agendamento.TransicaoStatusInvalidaException;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.integracao.EstornoSolicitado;
import com.belagest.BelaGest.financeiro.integracao.FormaPagamentoEstorno;
import com.belagest.BelaGest.financeiro.integracao.ReceitaEstornavel;
import com.belagest.BelaGest.shared.ChaveIdempotenciaReutilizadaException;

/** Cancelamento de agendamento com estornos na mesma transação, em PostgreSQL real. */
class CancelamentoAgendamentoIT extends EstornoITBase {

	@MockitoSpyBean
	private LancamentoConsultas consultas;

	// Falha real do banco no último passo da operação (o registro da chave de idempotência)
	private void falharAoRegistrarIdempotencia() {
		jdbc.execute("CREATE OR REPLACE FUNCTION falha_teste() RETURNS trigger AS $$ BEGIN "
				+ "RAISE EXCEPTION 'falha simulada'; END $$ LANGUAGE plpgsql");
		jdbc.execute("CREATE TRIGGER trg_falha_teste BEFORE INSERT ON operacao_idempotente "
				+ "FOR EACH ROW EXECUTE FUNCTION falha_teste()");
	}

	private void restaurarRegistroDeIdempotencia() {
		jdbc.execute("DROP TRIGGER IF EXISTS trg_falha_teste ON operacao_idempotente");
		jdbc.execute("DROP FUNCTION IF EXISTS falha_teste()");
	}

	@AfterEach
	void removerFalhaSimulada() {
		restaurarRegistroDeIdempotencia();
	}

	private static EstornoSolicitado est(Long receitaId, String valor) {
		return new EstornoSolicitado(receitaId, bd(valor), hoje(), FormaPagamentoEstorno.DINHEIRO);
	}

	private AgendamentoCancelamentoResultado cancelar(Long agendamentoId, UUID chave, String motivo,
			EstornoSolicitado... estornos) {
		return agendamentoService.cancelarComEstornos(agendamentoId,
				new AgendamentoCancelamentoComando(motivo, List.of(estornos)), chave);
	}

	private AgendamentoCancelamentoResultado cancelar(Long agendamentoId, EstornoSolicitado... estornos) {
		return cancelar(agendamentoId, UUID.randomUUID(), null, estornos);
	}

	/** Estado observável da operação: nada pode mudar quando ela é rejeitada. */
	private record Foto(String statusAgendamento, int historicoAgendamento, long lancamentos, long eventos,
			long estornos, long operacoes, List<String> statusDosLancamentos) {
	}

	private Foto foto() {
		return new Foto(statusAgendamento(agendamento), historicoDoAgendamento(agendamento).size(),
				contarLancamentos(), contarHistorico(), contarEstornos(), contarOperacoesIdempotentes(),
				jdbc.queryForList("SELECT status FROM lancamento_financeiro ORDER BY id", String.class));
	}

	private String statusAgendamento(Long id) {
		return jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, id);
	}

	// ------------------------------------------------------------------ listagem

	@Test
	void listaReceitasPagasComValoresEstornadosEEstornaveis() {
		Long a = pagaNoAgendamento("60.00");
		Long b = pagaNoAgendamento("40.00");
		service.criar(comAgendamento(receitaPendente("10.00"), agendamento), null); // pendente não entra
		estornar(a, "25.00");

		List<ReceitaEstornavel> receitas = agendamentoService.receitasEstornaveis(agendamento);

		assertThat(receitas).hasSize(2);
		ReceitaEstornavel ra = receitas.get(0);
		assertThat(ra.receitaId()).isEqualTo(a);
		assertThat(ra.valorOriginal()).isEqualByComparingTo("60.00");
		assertThat(ra.valorJaEstornado()).isEqualByComparingTo("25.00");
		assertThat(ra.valorRestanteEstornavel()).isEqualByComparingTo("35.00");
		assertThat(ra.formaPagamentoOriginal()).isEqualTo(FormaPagamentoEstorno.PIX);
		assertThat(ra.dataPagamentoOriginal()).isEqualTo(hoje());
		ReceitaEstornavel rb = receitas.get(1);
		assertThat(rb.receitaId()).isEqualTo(b);
		assertThat(rb.valorJaEstornado()).isEqualByComparingTo("0");
		assertThat(rb.valorRestanteEstornavel()).isEqualByComparingTo("40.00");
	}

	@Test
	void listagemDeOutraUsuariaOuInexistenteEhNaoEncontrada() {
		pagaNoAgendamento("60.00");
		autenticarComo(bia);

		assertThatThrownBy(() -> agendamentoService.receitasEstornaveis(agendamento))
				.isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> agendamentoService.receitasEstornaveis(Long.MAX_VALUE))
				.isInstanceOf(AgendamentoNaoEncontradoException.class);
	}

	// ------------------------------------------------------------------ cancelamento

	@Test
	void cancelaSemReceitaPagaEMotivoEhOpcional() {
		AgendamentoCancelamentoResultado r = cancelar(agendamento);

		assertThat(r.repetida()).isFalse();
		assertThat(r.estornos()).isEmpty();
		assertThat(r.agendamento().status().name()).isEqualTo("CANCELADO");
		assertThat(r.agendamento().dataCancelamento()).isNotNull();
		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
		List<java.util.Map<String, Object>> historico = historicoDoAgendamento(agendamento);
		assertThat(historico).hasSize(2);
		assertThat(historico.get(1)).containsEntry("status_anterior", "AGENDADO")
				.containsEntry("status_novo", "CANCELADO").containsEntry("motivo", null);
		assertThat(contarOperacoesIdempotentes()).isEqualTo(1);
	}

	@Test
	void motivoInformadoFicaNoHistoricoDoAgendamento() {
		cancelar(agendamento, UUID.randomUUID(), "  Cliente desistiu  ");

		assertThat(historicoDoAgendamento(agendamento).get(1)).containsEntry("motivo", "Cliente desistiu");
	}

	@Test
	void cancelaAgendamentoConfirmado() {
		agendamentoService.confirmar(agendamento);

		cancelar(agendamento);

		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
	}

	@Test
	void cancelaComEstornoIntegralNaMesmaOperacao() {
		Long receita = pagaNoAgendamento("100.00");

		AgendamentoCancelamentoResultado r = cancelar(agendamento, est(receita, "100.00"));

		assertThat(r.estornos()).hasSize(1);
		assertThat(r.estornos().get(0).receitaId()).isEqualTo(receita);
		assertThat(r.estornos().get(0).valorEstorno()).isEqualByComparingTo("100.00");
		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
		Long estornoId = r.estornos().get(0).estornoId();
		assertThat(linha(estornoId)).containsEntry("tipo", "ESTORNO").containsEntry("origem_id", receita)
				.containsEntry("status", "PAGO").containsEntry("forma_pagamento", "DINHEIRO");
		assertThat(eventos(estornoId)).hasSize(1);
		assertThat(eventos(estornoId).get(0)).containsEntry("tipo_evento", "CRIACAO")
				.containsEntry("status_novo", "PAGO").containsEntry("origem", "CANCELAMENTO_AGENDAMENTO");
	}

	@Test
	void estornosParciaisMultiplosDaMesmaReceitaCompletamOValor() {
		Long receita = pagaNoAgendamento("100.00");

		AgendamentoCancelamentoResultado r = cancelar(agendamento, est(receita, "30.00"), est(receita, "30.00"),
				est(receita, "40.00"));

		assertThat(r.estornos()).hasSize(3);
		assertThat(contarEstornos()).isEqualTo(3);
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
	}

	@Test
	void estornosEmVariasReceitasComDatasEFormasProprias() {
		Long a = pagaNoAgendamento("60.00");
		Long b = pagaNoAgendamento("40.00");

		AgendamentoCancelamentoResultado r = cancelar(agendamento, UUID.randomUUID(), null,
				new EstornoSolicitado(a, bd("60.00"), hoje(), FormaPagamentoEstorno.PIX),
				new EstornoSolicitado(b, bd("40.00"), hoje(), FormaPagamentoEstorno.CARTAO_CREDITO));

		assertThat(r.estornos()).extracting(e -> e.formaPagamentoEstorno())
				.containsExactly(FormaPagamentoEstorno.PIX, FormaPagamentoEstorno.CARTAO_CREDITO);
		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
	}

	@Test
	void estornosInsuficientesRejeitamECancelamentoNaoMudaNada() {
		Long receita = pagaNoAgendamento("100.00");
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "99.99")))
				.isInstanceOf(AgendamentoComValorRecebidoException.class).hasMessageContaining("0.01");
		assertThatThrownBy(() -> cancelar(agendamento)).isInstanceOf(AgendamentoComValorRecebidoException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusNoBanco(pendente)).isEqualTo("PENDENTE");
	}

	@Test
	void estornoAcimaDoRestanteEstornavelEhRejeitadoESemEfeito() {
		Long receita = pagaNoAgendamento("100.00");
		estornar(receita, "40.00");
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "60.01")))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "30.00"), est(receita, "30.01")))
				.isInstanceOf(LancamentoConflitoException.class);

		assertThat(foto()).isEqualTo(antes);
	}

	@Test
	void estornoJaFeitoAntesContaParaCancelarSoComORestante() {
		Long receita = pagaNoAgendamento("100.00");
		estornar(receita, "40.00");

		cancelar(agendamento, est(receita, "60.00"));

		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void receitasPendentesDoAgendamentoSaoCanceladasComHistorico() {
		Long paga = pagaNoAgendamento("50.00");
		Long pendente1 = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		Long pendente2 = service.criar(comAgendamento(receitaPendente("20.00"), agendamento), null).lancamento().id();
		Long avulsa = service.criar(receitaPendente("70.00"), null).lancamento().id();
		long eventosAntes = eventos(pendente1).size();

		AgendamentoCancelamentoResultado r = cancelar(agendamento, est(paga, "50.00"));

		assertThat(r.receitasPendentesCanceladas()).containsExactly(pendente1, pendente2);
		for (Long id : List.of(pendente1, pendente2)) {
			assertThat(statusNoBanco(id)).isEqualTo("CANCELADO");
			assertThat(linha(id).get("data_cancelamento")).isNotNull();
			List<java.util.Map<String, Object>> eventos = eventos(id);
			assertThat(eventos).hasSize((int) eventosAntes + 1);
			assertThat(eventos.get(eventos.size() - 1)).containsEntry("tipo_evento", "TRANSICAO_STATUS")
					.containsEntry("status_anterior", "PENDENTE").containsEntry("status_novo", "CANCELADO")
					.containsEntry("origem", "CANCELAMENTO_AGENDAMENTO");
		}
		assertThat(statusNoBanco(avulsa)).isEqualTo("PENDENTE"); // outras receitas não são afetadas
		assertThat(statusNoBanco(paga)).isEqualTo("PAGO");
	}

	@Test
	void receitaCompensatoriaPagaTambemPrecisaSerEstornada() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "100.00");
		LancamentoResponse compensatoria = corrigir(estorno.id(), "100.00");

		assertThatThrownBy(() -> cancelar(agendamento)).isInstanceOf(AgendamentoComValorRecebidoException.class);
		cancelar(agendamento, est(compensatoria.id(), "100.00"));

		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void agendamentoConcluidoOuCanceladoNaoPodeSerCancelado() {
		Long receita = pagaNoAgendamento("100.00");
		agendamentoService.confirmar(agendamento);
		agendamentoService.concluir(agendamento);
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00")))
				.isInstanceOf(TransicaoStatusInvalidaException.class);
		assertThatThrownBy(() -> cancelar(agendamento)).isInstanceOf(TransicaoStatusInvalidaException.class);
		assertThatThrownBy(() -> agendamentoService.cancelar(agendamento, null, java.util.UUID.randomUUID()))
				.isInstanceOf(TransicaoStatusInvalidaException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusAgendamento(agendamento)).isEqualTo("CONCLUIDO");

		Long outro = novoAgendamento(31);
		cancelar(outro);
		assertThatThrownBy(() -> cancelar(outro)).isInstanceOf(TransicaoStatusInvalidaException.class);
	}

	@Test
	void receitaDeOutroAgendamentoOuNaoPagaEhRejeitadaEDesfazEstornosAnteriores() {
		Long receita = pagaNoAgendamento("100.00");
		Long outroAgendamento = novoAgendamento(31);
		Long receitaDoOutro = pagaNoAgendamento(outroAgendamento, "50.00");
		Long pendente = service.criar(comAgendamento(receitaPendente("10.00"), agendamento), null).lancamento().id();
		Foto antes = foto();

		// O primeiro estorno é válido; o segundo aponta para receita de outro agendamento
		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00"), est(receitaDoOutro, "10.00")))
				.isInstanceOf(ReferenciaNaoEncontradaException.class);
		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00"), est(pendente, "10.00")))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00"), est(Long.MAX_VALUE, "10.00")))
				.isInstanceOf(LancamentoNaoEncontradoException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(liquido(outroAgendamento)).isEqualByComparingTo("50.00");
	}

	@Test
	void dadosInvalidosDeEstornoNaoAlteramNada() {
		Long receita = pagaNoAgendamento("100.00");
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, UUID.randomUUID(), null,
				new EstornoSolicitado(receita, bd("100.00"), hoje().plusDays(1), FormaPagamentoEstorno.PIX)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "0.00")))
				.isInstanceOf(LancamentoInvalidoException.class);

		assertThat(foto()).isEqualTo(antes);
	}

	@Test
	void outraUsuariaNaoCancelaNemEstornaAgendamentoAlheio() {
		Long receita = pagaNoAgendamento("100.00");
		Foto antes = foto();
		autenticarComo(bia);

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00")))
				.isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> cancelar(Long.MAX_VALUE)).isInstanceOf(AgendamentoNaoEncontradoException.class);

		autenticarComo(ana);
		assertThat(foto()).isEqualTo(antes);
	}

	@Test
	void cancelamentoSemChaveSoValeSemEstornos() {
		Long receita = pagaNoAgendamento("100.00");
		Foto antes = foto();

		assertThatThrownBy(() -> agendamentoService.cancelarComEstornos(agendamento,
				new AgendamentoCancelamentoComando(null, List.of(est(receita, "100.00"))), null))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThat(foto()).isEqualTo(antes);

		// o caminho legado (PATCH de status) segue as mesmas regras: sem estorno, só com saldo líquido zero
		assertThatThrownBy(() -> agendamentoService.cancelar(agendamento, null, java.util.UUID.randomUUID()))
				.isInstanceOf(AgendamentoComValorRecebidoException.class);
		Long outro = novoAgendamento(31);
		agendamentoService.cancelar(outro, "motivo", java.util.UUID.randomUUID());
		assertThat(statusAgendamento(outro)).isEqualTo("CANCELADO");
	}

	// ------------------------------------------------------------------ idempotência sem estornos

	@Test
	void cancelamentoSemEstornosExigeChaveEARejeitadoSemMudarNada() {
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		Foto antes = foto();

		assertThatThrownBy(() -> agendamentoService.cancelarComEstornos(agendamento,
				new AgendamentoCancelamentoComando(null, List.of()), null))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> agendamentoService.cancelar(agendamento, "motivo", null))
				.isInstanceOf(AgendamentoInvalidoException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusNoBanco(pendente)).isEqualTo("PENDENTE");
	}

	@Test
	void cancelamentoSemEstornosRepetidoComAMesmaChaveDevolveOOriginalSemEfeitos() {
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		UUID chave = UUID.randomUUID();

		AgendamentoCancelamentoResultado primeiro = cancelar(agendamento, chave, "Desistiu");
		Foto depois = foto();
		long eventosDaBaixa = eventos(pendente).size();
		AgendamentoCancelamentoResultado repetido = cancelar(agendamento, chave, "Desistiu");

		assertThat(primeiro.repetida()).isFalse();
		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.receitasPendentesCanceladas()).containsExactly(pendente);
		assertThat(repetido.agendamento().status().name()).isEqualTo("CANCELADO");
		assertThat(foto()).isEqualTo(depois);
		assertThat(eventos(pendente)).hasSize((int) eventosDaBaixa);
		assertThat(historicoDoAgendamento(agendamento)).hasSize(2);
	}

	@Test
	void chaveDeCancelamentoSemEstornosReutilizadaComOutroMotivoOuAgendamentoEhConflito() {
		UUID chave = UUID.randomUUID();
		cancelar(agendamento, chave, "Desistiu");
		Long outro = novoAgendamento(31);
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, chave, "Outro motivo"))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		assertThatThrownBy(() -> cancelar(agendamento, chave, null))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		assertThatThrownBy(() -> cancelar(outro, chave, "Desistiu"))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusAgendamento(outro)).isEqualTo("AGENDADO");
	}

	@Test
	void cancelamentosDuplicadosConcorrentesSemEstornosExecutamUmaUnicaVez() throws Exception {
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		UUID chave = UUID.randomUUID();
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<AgendamentoCancelamentoResultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return cancelar(agendamento, chave, "Desistiu");
			}));
		}
		largada.countDown();

		long novos = 0;
		for (Future<AgendamentoCancelamentoResultado> futuro : futuros) {
			novos += aguardar(futuro).repetida() ? 0 : 1;
		}
		assertThat(novos).isEqualTo(1);
		assertThat(contarOperacoesIdempotentes()).isEqualTo(1);
		assertThat(historicoDoAgendamento(agendamento)).hasSize(2);
		assertThat(eventos(pendente)).hasSize(2); // criação + uma única baixa
	}

	@Test
	void rotaLegadaDeCancelamentoSegueAsMesmasRegrasDeIdempotencia() {
		UUID chave = UUID.randomUUID();

		AgendamentoResultado primeiro = agendamentoService.cancelar(agendamento, "Desistiu", chave);
		Foto depois = foto();
		AgendamentoResultado repetido = agendamentoService.cancelar(agendamento, "Desistiu", chave);

		assertThat(primeiro.status().name()).isEqualTo("CANCELADO");
		assertThat(repetido.status().name()).isEqualTo("CANCELADO");
		assertThat(foto()).isEqualTo(depois);
		assertThatThrownBy(() -> agendamentoService.cancelar(agendamento, "Outro", chave))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		// A rota legada e a nova compartilham a operação: mesmo pedido lógico, mesma chave
		assertThat(cancelar(agendamento, chave, "Desistiu").repetida()).isTrue();
		assertThat(foto()).isEqualTo(depois);
	}

	// ------------------------------------------------------------------ atomicidade

	@Test
	void falhaNoHistoricoDoPrimeiroEstornoDesfazTudo() {
		Long receita = pagaNoAgendamento("100.00");
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		Foto antes = foto();
		doThrow(new IllegalStateException("falha simulada")).when(consultas)
				.registrarEvento(any(), any(), any(), any(), any(), any(), any(), any(), any());

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "40.00"), est(receita, "60.00")))
				.isInstanceOf(IllegalStateException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusNoBanco(pendente)).isEqualTo("PENDENTE");
	}

	@Test
	void falhaNoHistoricoDoSegundoEstornoDesfazOPrimeiro() {
		Long receita = pagaNoAgendamento("100.00");
		Foto antes = foto();
		doCallRealMethod().doThrow(new IllegalStateException("falha simulada")).when(consultas)
				.registrarEvento(any(), any(), any(), any(), any(), any(), any(), any(), any());

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "40.00"), est(receita, "60.00")))
				.isInstanceOf(IllegalStateException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(contarEstornos()).isZero();
	}

	@Test
	void falhaNoHistoricoDaBaixaDeReceitaPendenteDesfazEstornosEBaixas() {
		Long receita = pagaNoAgendamento("100.00");
		Long pendente1 = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		Long pendente2 = service.criar(comAgendamento(receitaPendente("20.00"), agendamento), null).lancamento().id();
		Foto antes = foto();
		// 1ª chamada (histórico do estorno) e 2ª (primeira baixa) funcionam; a 3ª falha
		doCallRealMethod().doCallRealMethod().doThrow(new IllegalStateException("falha simulada")).when(consultas)
				.registrarEvento(any(), any(), any(), any(), any(), any(), any(), any(), any());

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00")))
				.isInstanceOf(IllegalStateException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusNoBanco(pendente1)).isEqualTo("PENDENTE");
		assertThat(statusNoBanco(pendente2)).isEqualTo("PENDENTE");
		assertThat(statusAgendamento(agendamento)).isEqualTo("AGENDADO");
	}

	@Test
	void falhaNoUltimoPassoDesfazAteAMudancaDeStatusEOHistoricoDoAgendamento() {
		Long receita = pagaNoAgendamento("100.00");
		Foto antes = foto();
		falharAoRegistrarIdempotencia();

		assertThatThrownBy(() -> cancelar(agendamento, est(receita, "100.00")))
				.hasMessageContaining("falha simulada");

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusAgendamento(agendamento)).isEqualTo("AGENDADO");
		assertThat(contarEstornos()).isZero();
	}

	@Test
	void aposUmaFalhaARepeticaoComAMesmaChaveExecutaDeVerdade() {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		falharAoRegistrarIdempotencia();

		assertThatThrownBy(() -> cancelar(agendamento, chave, null, est(receita, "100.00")))
				.hasMessageContaining("falha simulada");
		restaurarRegistroDeIdempotencia();
		AgendamentoCancelamentoResultado r = cancelar(agendamento, chave, null, est(receita, "100.00"));

		assertThat(r.repetida()).isFalse();
		assertThat(contarEstornos()).isEqualTo(1);
		assertThat(statusAgendamento(agendamento)).isEqualTo("CANCELADO");
	}

	// ------------------------------------------------------------------ idempotência

	@Test
	void cancelamentoRepetidoComAMesmaChaveNaoDuplicaEstornos() {
		Long receita = pagaNoAgendamento("100.00");
		Long pendente = service.criar(comAgendamento(receitaPendente("30.00"), agendamento), null).lancamento().id();
		UUID chave = UUID.randomUUID();

		AgendamentoCancelamentoResultado primeiro = cancelar(agendamento, chave, "motivo",
				est(receita, "40.00"), est(receita, "60.00"));
		Foto depoisDoPrimeiro = foto();
		AgendamentoCancelamentoResultado repetido = cancelar(agendamento, chave, "motivo",
				est(receita, "40.00"), est(receita, "60.00"));

		assertThat(primeiro.repetida()).isFalse();
		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.estornos()).isEqualTo(primeiro.estornos());
		assertThat(repetido.receitasPendentesCanceladas()).containsExactly(pendente);
		assertThat(repetido.agendamento().status().name()).isEqualTo("CANCELADO");
		assertThat(foto()).isEqualTo(depoisDoPrimeiro);
		assertThat(contarEstornos()).isEqualTo(2);
	}

	@Test
	void mesmaChaveComPedidoDiferenteEhConflito() {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		cancelar(agendamento, chave, null, est(receita, "100.00"));
		Foto antes = foto();

		assertThatThrownBy(() -> cancelar(agendamento, chave, null, est(receita, "99.00")))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		assertThatThrownBy(() -> cancelar(agendamento, chave, "outro motivo", est(receita, "100.00")))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		assertThatThrownBy(() -> cancelar(agendamento, chave, null))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);
		Long outro = novoAgendamento(31);
		assertThatThrownBy(() -> cancelar(outro, chave, null, est(receita, "100.00")))
				.isInstanceOf(ChaveIdempotenciaReutilizadaException.class);

		assertThat(foto()).isEqualTo(antes);
		assertThat(statusAgendamento(outro)).isEqualTo("AGENDADO");
	}

	@Test
	void chaveDeEstornoOuPagamentoNaoServeParaCancelar() {
		UUID chave = UUID.randomUUID();
		Long paga10 = service.criar(comAgendamento(receitaPaga("10.00"), agendamento), chave).lancamento().id();
		Long paga90 = pagaNoAgendamento("90.00");

		// A chave só existe em lancamento_financeiro: o cancelamento a trata como nova e as chaves
		// derivadas dos estornos são distintas, então não há colisão nem duplicidade
		AgendamentoCancelamentoResultado r = cancelar(agendamento, chave, null, est(paga10, "10.00"),
				est(paga90, "90.00"));

		assertThat(r.repetida()).isFalse();
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void cancelamentosDuplicadosConcorrentesExecutamUmaUnicaVez() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<AgendamentoCancelamentoResultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return cancelar(agendamento, chave, null, est(receita, "40.00"), est(receita, "60.00"));
			}));
		}
		largada.countDown();

		long novos = 0;
		for (Future<AgendamentoCancelamentoResultado> futuro : futuros) {
			AgendamentoCancelamentoResultado r = aguardar(futuro);
			novos += r.repetida() ? 0 : 1;
			assertThat(r.estornos()).hasSize(2);
		}
		assertThat(novos).isEqualTo(1);
		assertThat(contarEstornos()).isEqualTo(2);
		assertThat(contarOperacoesIdempotentes()).isEqualTo(1);
		assertThat(historicoDoAgendamento(agendamento)).hasSize(2);
	}

	@Test
	void cancelamentosDistintosConcorrentesDoMesmoAgendamentoCancelamUmaVez() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<AgendamentoCancelamentoResultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return cancelar(agendamento, est(receita, "100.00"));
			}));
		}
		largada.countDown();

		int sucessos = 0;
		for (Future<AgendamentoCancelamentoResultado> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (java.util.concurrent.ExecutionException ex) {
				assertThat(ex.getCause()).isInstanceOf(TransicaoStatusInvalidaException.class);
			}
		}
		assertThat(sucessos).isEqualTo(1);
		assertThat(contarEstornos()).isEqualTo(1);
	}
}
