package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.financeiro.LancamentoFinanceiroService.Resultado;
import com.belagest.BelaGest.financeiro.dto.CorrecaoRequest;
import com.belagest.BelaGest.financeiro.dto.EstornoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PagamentoRequest;

/** Estornos, correções e idempotência obrigatória, em PostgreSQL real. */
class EstornoServiceIT extends EstornoITBase {

	// ------------------------------------------------------------------ estorno

	@Test
	void estornoParcialEIntegralDevolvemSaldoEDerivamAtribuicaoDaReceita() {
		Long receita = pagaNoAgendamento("100.00");

		LancamentoResponse parcial = estornar(receita, "30.00");

		assertThat(parcial.tipo()).isEqualTo(TipoLancamento.ESTORNO);
		assertThat(parcial.status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(parcial.origemId()).isEqualTo(receita);
		assertThat(parcial.valor()).isEqualByComparingTo("30.00");
		assertThat(parcial.formaPagamento()).isEqualTo(FormaPagamento.DINHEIRO);
		assertThat(parcial.dataPagamento()).isEqualTo(hoje());
		// Categoria, agendamento e cliente são derivados da receita original
		assertThat(parcial.categoriaId()).isEqualTo(receitaAna);
		assertThat(parcial.agendamentoId()).isEqualTo(agendamento);
		assertThat(parcial.clienteId()).isEqualTo(clienteAna.getId());
		Map<String, Object> linha = linha(parcial.id());
		assertThat(linha.get("categoria_id")).isNull();
		assertThat(linha.get("agendamento_id")).isNull();
		assertThat(linha.get("cliente_id")).isNull();
		assertThat(linha.get("origem_id")).isEqualTo(receita);
		assertThat(liquido(agendamento)).isEqualByComparingTo("70.00");

		estornar(receita, "70.00");

		assertThat(liquido(agendamento)).isEqualByComparingTo("0.00");
		assertThat(statusNoBanco(receita)).isEqualTo("PAGO"); // a receita original não muda
	}

	@Test
	void estornoAumentaOSaldoRestanteDoAgendamento() {
		Long receita = pagaNoAgendamento("100.00");
		assertThatThrownBy(() -> pagaNoAgendamento("0.01")).isInstanceOf(LancamentoConflitoException.class);

		estornar(receita, "25.00");

		assertThat(pagaNoAgendamento("25.00")).isNotNull();
		assertThatThrownBy(() -> pagaNoAgendamento("0.01")).isInstanceOf(LancamentoConflitoException.class);
	}

	@Test
	void variosEstornosParciaisAteOTotalEDepoisRejeita() {
		Long receita = pagaNoAgendamento("100.00");

		estornar(receita, "10.00");
		estornar(receita, "20.50");
		estornar(receita, "69.50");

		assertThat(contarEstornos()).isEqualTo(3);
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
		assertThatThrownBy(() -> estornar(receita, "0.01")).isInstanceOf(LancamentoConflitoException.class);
		assertThat(contarEstornos()).isEqualTo(3);
	}

	@Test
	void estornoNaoPodeExcederOValorEstornavelRestante() {
		Long receita = pagaNoAgendamento("100.00");
		estornar(receita, "60.00");

		assertThatThrownBy(() -> estornar(receita, "40.01"))
				.isInstanceOf(LancamentoConflitoException.class)
				.hasMessageContaining("40.00");

		assertThat(estornar(receita, "40.00").valor()).isEqualByComparingTo("40.00");
	}

	@Test
	void valorDoEstornoPrecisaSerPositivoComNoMaximoDuasCasas() {
		Long receita = pagaNoAgendamento("100.00");

		for (String valor : new String[] { "0", "0.00", "-1.00", "1.001" }) {
			assertThatThrownBy(() -> estornoService.estornar(receita,
					new EstornoRequest(bd(valor), hoje(), FormaPagamento.PIX), UUID.randomUUID()))
					.as(valor).isInstanceOf(LancamentoInvalidoException.class);
		}
		assertThat(contarEstornos()).isZero();
	}

	@Test
	void dataDoEstornoNaoPodeSerFuturaNemAnteriorAoPagamentoOriginal() {
		Long receita = service.criar(comAgendamento(comData(receitaPaga("100.00"), null, hoje().minusDays(5)),
				agendamento), UUID.randomUUID()).lancamento().id();

		assertThatThrownBy(() -> estornoService.estornar(receita,
				new EstornoRequest(bd("10.00"), hoje().plusDays(1), FormaPagamento.PIX), UUID.randomUUID()))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> estornoService.estornar(receita,
				new EstornoRequest(bd("10.00"), hoje().minusDays(6), FormaPagamento.PIX), UUID.randomUUID()))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(contarEstornos()).isZero();

		// Na data do pagamento original e hoje são válidas
		assertThat(estornarEm(receita, hoje().minusDays(5)).dataPagamento()).isEqualTo(hoje().minusDays(5));
		assertThat(estornarEm(receita, hoje()).dataPagamento()).isEqualTo(hoje());
	}

	private LancamentoResponse estornarEm(Long receita, java.time.LocalDate data) {
		return estornoService.estornar(receita, new EstornoRequest(bd("10.00"), data, FormaPagamento.PIX),
				UUID.randomUUID()).lancamento();
	}

	@Test
	void dataEFormaDoEstornoSaoIndependentesDasDoPagamentoOriginal() {
		Long receita = service.criar(comForma(comAgendamento(receitaPaga("100.00"), agendamento),
				FormaPagamento.CARTAO_CREDITO), UUID.randomUUID()).lancamento().id();

		LancamentoResponse a = estornoService.estornar(receita,
				new EstornoRequest(bd("10.00"), hoje(), FormaPagamento.PIX), UUID.randomUUID()).lancamento();
		LancamentoResponse b = estornoService.estornar(receita,
				new EstornoRequest(bd("20.00"), hoje(), FormaPagamento.DINHEIRO), UUID.randomUUID()).lancamento();

		assertThat(a.formaPagamento()).isEqualTo(FormaPagamento.PIX);
		assertThat(b.formaPagamento()).isEqualTo(FormaPagamento.DINHEIRO);
		assertThat(linha(receita).get("forma_pagamento")).isEqualTo("CARTAO_CREDITO");
	}

	@Test
	void estornoDeOutraUsuariaOuInexistenteEhNaoEncontradoESemEfeito() {
		Long receita = pagaNoAgendamento("100.00");
		autenticarComo(bia);

		assertThatThrownBy(() -> estornar(receita, "10.00")).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> estornar(Long.MAX_VALUE, "10.00")).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> estornar(0L, "10.00")).isInstanceOf(LancamentoNaoEncontradoException.class);

		assertThat(contarEstornos()).isZero();
		autenticarComo(ana);
		assertThat(liquido(agendamento)).isEqualByComparingTo("100.00");
	}

	@Test
	void apenasReceitasPagasPodemSerEstornadas() {
		Long pendente = service.criar(receitaPendente("50.00"), null).lancamento().id();
		Long cancelada = service.criar(receitaPendente("50.00"), null).lancamento().id();
		service.cancelar(cancelada, null);
		Long despesaPaga = service.criar(despesaPaga("50.00"), UUID.randomUUID()).lancamento().id();
		Long receita = pagaNoAgendamento("100.00");
		Long estorno = estornar(receita, "10.00").id();

		for (Long alvo : List.of(pendente, cancelada, despesaPaga, estorno)) {
			assertThatThrownBy(() -> estornar(alvo, "1.00")).as(alvo.toString())
					.isInstanceOf(LancamentoConflitoException.class);
		}
		assertThat(contarEstornos()).isEqualTo(1);
	}

	@Test
	void estornoDeReceitaAvulsaUsaClienteDaReceita() {
		Long receita = pagaAvulsa("80.00");

		LancamentoResponse estorno = estornar(receita, "80.00");

		assertThat(estorno.agendamentoId()).isNull();
		assertThat(estorno.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(estorno.clienteNome()).isEqualTo("Carla");
		assertThat(estorno.categoriaId()).isEqualTo(receitaAna);
		assertThat(linha(estorno.id()).get("cliente_id")).isNull();
	}

	@Test
	void estornoGravaHistoricoDeCriacaoENaoPodeSerEditadoPagoNemCancelado() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");

		List<Map<String, Object>> eventos = eventos(estorno.id());
		assertThat(eventos).hasSize(1);
		assertThat(eventos.get(0)).containsEntry("tipo_evento", "CRIACAO").containsEntry("status_anterior", null)
				.containsEntry("status_novo", "PAGO").containsEntry("origem", "USUARIO");

		assertThatThrownBy(() -> service.cancelar(estorno.id(), null)).isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> service.pagar(estorno.id(),
				new PagamentoRequest(hoje(), FormaPagamento.PIX), UUID.randomUUID()))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> service.editar(estorno.id(), new com.belagest.BelaGest.financeiro.dto
				.LancamentoEdicaoRequest("x", bd("1.00"), hoje().plusDays(1), receitaAna, null, null, null, null)))
				.isInstanceOf(RuntimeException.class);
		assertThat(statusNoBanco(estorno.id())).isEqualTo("PAGO");
		assertThat(eventos(estorno.id())).hasSize(1);
	}

	@Test
	void receitaCompensatoriaPodeSerEstornada() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		LancamentoResponse compensatoria = corrigir(estorno.id(), "40.00");

		LancamentoResponse novo = estornar(compensatoria.id(), "15.00");

		assertThat(novo.origemId()).isEqualTo(compensatoria.id());
		assertThat(novo.agendamentoId()).isEqualTo(agendamento);
		assertThat(liquido(agendamento)).isEqualByComparingTo("85.00");
		assertThatThrownBy(() -> estornar(compensatoria.id(), "25.01")).isInstanceOf(LancamentoConflitoException.class);
	}

	// ------------------------------------------------------------------ concorrência

	@Test
	void doisEstornosConcorrentesQueSomadosExcedemOLimiteAceitamApenasUm() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Resultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return estornoService.estornar(receita, pedido("60.00"), UUID.randomUUID());
			}));
		}
		largada.countDown();

		int sucessos = 0;
		int conflitos = 0;
		for (Future<Resultado> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException ex) {
				assertThat(ex.getCause()).isInstanceOf(LancamentoConflitoException.class);
				conflitos++;
			}
		}
		assertThat(sucessos).isEqualTo(1);
		assertThat(conflitos).isEqualTo(1);
		assertThat(liquido(agendamento)).isEqualByComparingTo("40.00");
	}

	@Test
	void muitosEstornosConcorrentesNuncaUltrapassamOValorDaReceita() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Resultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return estornoService.estornar(receita, pedido("20.00"), UUID.randomUUID());
			}));
		}
		largada.countDown();

		int sucessos = 0;
		for (Future<Resultado> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException ex) {
				assertThat(ex.getCause()).isInstanceOf(LancamentoConflitoException.class);
			}
		}
		assertThat(sucessos).isEqualTo(5);
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");
		assertThat(contarEstornos()).isEqualTo(5);
	}

	@Test
	void requisicoesDuplicadasConcorrentesComAMesmaChaveGravamUmUnicoEstorno() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Resultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return estornoService.estornar(receita, pedido("30.00"), chave);
			}));
		}
		largada.countDown();

		long novos = 0;
		Long id = null;
		for (Future<Resultado> futuro : futuros) {
			Resultado r = aguardar(futuro);
			id = id == null ? r.lancamento().id() : id;
			assertThat(r.lancamento().id()).isEqualTo(id);
			novos += r.repetida() ? 0 : 1;
		}
		assertThat(novos).isEqualTo(1);
		assertThat(contarEstornos()).isEqualTo(1);
		assertThat(eventos(id)).hasSize(1);
		assertThat(liquido(agendamento)).isEqualByComparingTo("70.00");
	}

	// ------------------------------------------------------------------ idempotência

	@Test
	void mesmaChaveEMesmaRequisicaoDevolveOResultadoOriginalSemDuplicar() {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();

		Resultado primeiro = estornoService.estornar(receita, pedido("30.00"), chave);
		Resultado repetido = estornoService.estornar(receita, pedido("30.00"), chave);

		assertThat(primeiro.repetida()).isFalse();
		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.lancamento().id()).isEqualTo(primeiro.lancamento().id());
		assertThat(contarEstornos()).isEqualTo(1);
		assertThat(liquido(agendamento)).isEqualByComparingTo("70.00");
	}

	@Test
	void repeticaoContinuaIdempotenteMesmoDepoisDoSaldoSerConsumido() {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		estornoService.estornar(receita, pedido("100.00"), chave);

		Resultado repetido = estornoService.estornar(receita, pedido("100.00"), chave);

		assertThat(repetido.repetida()).isTrue();
		assertThat(contarEstornos()).isEqualTo(1);
	}

	@Test
	void mesmaChaveComRequisicaoDiferenteEhConflito() {
		Long receita = pagaNoAgendamento("100.00");
		Long outra = pagaAvulsa("50.00");
		UUID chave = UUID.randomUUID();
		estornoService.estornar(receita, pedido("30.00"), chave);

		assertThatThrownBy(() -> estornoService.estornar(receita, pedido("31.00"), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> estornoService.estornar(receita,
				new EstornoRequest(bd("30.00"), hoje(), FormaPagamento.PIX), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> estornoService.estornar(outra, pedido("30.00"), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThat(contarEstornos()).isEqualTo(1);
	}

	@Test
	void chaveDeOutraOperacaoNaoPodeSerReutilizadaEmEstorno() {
		UUID chave = UUID.randomUUID();
		Long paga = service.criar(comAgendamento(receitaPaga("100.00"), agendamento), chave).lancamento().id();

		assertThatThrownBy(() -> estornoService.estornar(paga, pedido("10.00"), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThat(contarEstornos()).isZero();
	}

	@Test
	void estornosParciaisLegitimosUsamChavesDistintas() {
		Long receita = pagaNoAgendamento("100.00");

		LancamentoResponse a = estornoService.estornar(receita, pedido("30.00"), UUID.randomUUID()).lancamento();
		LancamentoResponse b = estornoService.estornar(receita, pedido("30.00"), UUID.randomUUID()).lancamento();

		assertThat(a.id()).isNotEqualTo(b.id());
		assertThat(liquido(agendamento)).isEqualByComparingTo("40.00");
	}

	@Test
	void chavesSaoIsoladasPorUsuaria() {
		Long receita = pagaNoAgendamento("100.00");
		UUID chave = UUID.randomUUID();
		estornoService.estornar(receita, pedido("10.00"), chave);

		autenticarComo(bia);
		Long receitaDaBia = service.criar(comCategoria(receitaPaga("20.00"), receitaBia), chave).lancamento().id();

		assertThat(receitaDaBia).isNotNull();
		autenticarComo(ana);
		assertThat(contarEstornos()).isEqualTo(1);
	}

	@Test
	void idempotencyKeyEhObrigatoriaEmTodaOperacaoQueCriaDinheiroPago() {
		Long receita = pagaNoAgendamento("100.00");
		Long estorno = estornar(receita, "10.00").id();
		Long pendente = service.criar(receitaPendente("20.00"), null).lancamento().id(); // pendente não exige chave
		long antes = contarLancamentos();

		assertThatThrownBy(() -> service.criar(receitaPaga("10.00"), null)).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.pagar(pendente, new PagamentoRequest(hoje(), FormaPagamento.PIX), null))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> estornoService.estornar(receita, pedido("10.00"), null))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> estornoService.corrigir(estorno, correcao("10.00"), null))
				.isInstanceOf(LancamentoInvalidoException.class);

		assertThat(contarLancamentos()).isEqualTo(antes);
		assertThat(statusNoBanco(pendente)).isEqualTo("PENDENTE");
	}

	// ------------------------------------------------------------------ correção

	@Test
	void correcaoCriaReceitaPagaCompensatoriaEPreservaOEstornoOriginal() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		Map<String, Object> antes = linha(estorno.id());
		List<Map<String, Object>> eventosAntes = eventos(estorno.id());
		UUID chave = UUID.randomUUID();
		CorrecaoRequest pedido = new CorrecaoRequest(bd("40.00"), ontem(), FormaPagamento.CARTAO_DEBITO);

		Resultado resultado = estornoService.corrigir(estorno.id(), pedido, chave);

		LancamentoResponse c = resultado.lancamento();
		assertThat(resultado.repetida()).isFalse();
		assertThat(c.tipo()).isEqualTo(TipoLancamento.RECEITA);
		assertThat(c.status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(c.corrigeId()).isEqualTo(estorno.id());
		assertThat(c.valor()).isEqualByComparingTo("40.00");
		assertThat(c.dataPagamento()).isEqualTo(ontem());
		assertThat(c.formaPagamento()).isEqualTo(FormaPagamento.CARTAO_DEBITO);
		assertThat(c.categoriaId()).isEqualTo(receitaAna);
		assertThat(c.agendamentoId()).isEqualTo(agendamento);
		assertThat(c.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(linha(c.id()).get("chave_idempotencia")).isEqualTo(chave);
		assertThat(eventos(c.id())).hasSize(1);
		assertThat(eventos(c.id()).get(0)).containsEntry("tipo_evento", "CRIACAO").containsEntry("status_novo", "PAGO");
		// o estorno e seu histórico ficam exatamente como estavam
		assertThat(linha(estorno.id())).isEqualTo(antes);
		assertThat(eventos(estorno.id())).isEqualTo(eventosAntes);
		assertThat(liquido(agendamento)).isEqualByComparingTo("100.00");
	}

	@Test
	void correcaoDeEstornoDeReceitaAvulsaPreservaOCliente() {
		Long receita = pagaAvulsa("60.00");
		LancamentoResponse estorno = estornar(receita, "60.00");

		LancamentoResponse c = corrigir(estorno.id(), "60.00");

		assertThat(c.agendamentoId()).isNull();
		assertThat(c.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(linha(c.id()).get("cliente_id")).isEqualTo(clienteAna.getId());
	}

	@Test
	void umaSoCorrecaoPorEstorno() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		corrigir(estorno.id(), "40.00");
		estornar(receita, "40.00"); // devolve saldo para que o saldo não seja a causa da rejeição
		long antes = contarLancamentos();

		assertThatThrownBy(() -> corrigir(estorno.id(), "40.00"))
				.isInstanceOf(LancamentoConflitoException.class).hasMessageContaining("já foi corrigido");

		assertThat(contarLancamentos()).isEqualTo(antes);
	}

	@Test
	void correcaoRepetidaComAMesmaChaveDevolveAOriginal() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		UUID chave = UUID.randomUUID();
		Resultado primeiro = estornoService.corrigir(estorno.id(), correcao("40.00"), chave);

		Resultado repetido = estornoService.corrigir(estorno.id(), correcao("40.00"), chave);

		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.lancamento().id()).isEqualTo(primeiro.lancamento().id());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id = ?",
				Long.class, estorno.id())).isEqualTo(1);
		assertThatThrownBy(() -> estornoService.corrigir(estorno.id(),
				new CorrecaoRequest(bd("40.00"), hoje(), FormaPagamento.PIX), chave))
				.isInstanceOf(LancamentoConflitoException.class);
	}

	@Test
	void correcaoConcorrentesDoMesmoEstornoCriamApenasUma() throws Exception {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		CountDownLatch largada = new CountDownLatch(1);

		List<Future<Resultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return estornoService.corrigir(estorno.id(), correcao("40.00"), UUID.randomUUID());
			}));
		}
		largada.countDown();

		int sucessos = 0;
		for (Future<Resultado> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException ex) {
				assertThat(ex.getCause()).isInstanceOf(LancamentoConflitoException.class);
			}
		}
		assertThat(sucessos).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id = ?",
				Long.class, estorno.id())).isEqualTo(1);
	}

	@Test
	void valorDaCorrecaoPrecisaSerIgualAoDoEstorno() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");

		for (String valor : new String[] { "39.99", "40.01", "100.00" }) {
			assertThatThrownBy(() -> corrigir(estorno.id(), valor)).as(valor)
					.isInstanceOf(LancamentoInvalidoException.class);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id IS NOT NULL",
				Long.class)).isZero();
	}

	@Test
	void dataDaCorrecaoNaoPodeSerFutura() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");

		assertThatThrownBy(() -> estornoService.corrigir(estorno.id(),
				new CorrecaoRequest(bd("40.00"), hoje().plusDays(1), FormaPagamento.PIX), UUID.randomUUID()))
				.isInstanceOf(LancamentoInvalidoException.class);
	}

	@Test
	void correcaoValidaOSaldoDoAgendamento() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		pagaNoAgendamento("40.00"); // o saldo devolvido pelo estorno foi consumido por outro pagamento
		long antes = contarLancamentos();

		assertThatThrownBy(() -> corrigir(estorno.id(), "40.00"))
				.isInstanceOf(LancamentoConflitoException.class).hasMessageContaining("saldo");

		assertThat(contarLancamentos()).isEqualTo(antes);
		assertThat(liquido(agendamento)).isEqualByComparingTo("100.00");
	}

	@Test
	void naoCorrigeEstornoDeAgendamentoCancelado() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "100.00");
		agendamentoService.cancelar(agendamento, null, java.util.UUID.randomUUID());
		long antes = contarLancamentos();

		assertThatThrownBy(() -> corrigir(estorno.id(), "100.00"))
				.isInstanceOf(LancamentoConflitoException.class).hasMessageContaining("cancelado");

		assertThat(contarLancamentos()).isEqualTo(antes);
		assertThat(statusNoBanco(estorno.id())).isEqualTo("PAGO");
	}

	@Test
	void somenteEstornosDaUsuariaPodemSerCorrigidos() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");

		assertThatThrownBy(() -> corrigir(receita, "100.00")).isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> corrigir(Long.MAX_VALUE, "40.00")).isInstanceOf(LancamentoNaoEncontradoException.class);
		autenticarComo(bia);
		assertThatThrownBy(() -> corrigir(estorno.id(), "40.00")).isInstanceOf(LancamentoNaoEncontradoException.class);

		autenticarComo(ana);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE corrige_id IS NOT NULL",
				Long.class)).isZero();
	}

	@Test
	void correcaoNaoExigeCategoriaAtivaMasUsaAOriginal() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "40.00");
		jdbc.update("UPDATE categoria_financeira SET ativa = false WHERE id = ?", receitaAna);

		LancamentoResponse c = corrigir(estorno.id(), "40.00");

		assertThat(c.categoriaId()).isEqualTo(receitaAna);
	}

	@Test
	void valorLiquidoDoAgendamentoContaReceitasCompensatoriasComoReceita() {
		Long receita = pagaNoAgendamento("100.00");
		LancamentoResponse estorno = estornar(receita, "100.00");
		assertThat(liquido(agendamento)).isEqualByComparingTo("0");

		corrigir(estorno.id(), "100.00");

		assertThat(liquido(agendamento)).isEqualByComparingTo("100.00");
		assertThat(totalPago(agendamento)).isEqualByComparingTo("200.00"); // receita + compensatória
		BigDecimal restante = BigDecimal.valueOf(100).subtract(liquido(agendamento));
		assertThat(restante).isEqualByComparingTo("0");
	}
}
