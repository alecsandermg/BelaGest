package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.financeiro.LancamentoFinanceiroService.Resultado;
import com.belagest.BelaGest.financeiro.dto.CancelamentoRequest;
import com.belagest.BelaGest.financeiro.dto.HistoricoResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoEdicaoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PagamentoRequest;
import com.belagest.BelaGest.financeiro.dto.PaginaResponse;

/** Regras de lançamentos financeiros em PostgreSQL real, com a usuária vinda do JWT. */
class LancamentoFinanceiroServiceIT extends LancamentoITBase {

	private LancamentoResponse criar(LancamentoRequest request) {
		return service.criar(request, UUID.randomUUID()).lancamento();
	}

	private PagamentoRequest pagamento() {
		return new PagamentoRequest(hoje(), FormaPagamento.PIX);
	}

	private LancamentoResponse pagar(Long id) {
		return service.pagar(id, pagamento(), UUID.randomUUID()).lancamento();
	}

	private LancamentoEdicaoRequest edicao(String descricao, String valor, LocalDate vencimento, Long categoria) {
		return new LancamentoEdicaoRequest(descricao, bd(valor), vencimento, categoria, null, null, null, null);
	}

	// ------------------------------------------------------------------ criação

	@Test
	void criaReceitaPendenteComHistoricoDeCriacao() {
		LancamentoResponse criado = criar(receitaPendente("80.50"));

		assertThat(criado.id()).isPositive();
		assertThat(criado.tipo()).isEqualTo(TipoLancamento.RECEITA);
		assertThat(criado.status()).isEqualTo(StatusLancamento.PENDENTE);
		assertThat(criado.categoriaNome()).isEqualTo("Serviços");
		assertThat(criado.valor()).isEqualByComparingTo("80.50");
		assertThat(criado.dataVencimento()).isEqualTo(hoje().plusDays(5));
		assertThat(criado.dataPagamento()).isNull();
		assertThat(criado.formaPagamento()).isNull();
		assertThat(criado.dataCriacao()).isNotNull();
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM lancamento_financeiro WHERE id = ?", Long.class,
				criado.id())).isEqualTo(ana.getId());

		List<HistoricoResponse> historico = service.historico(criado.id());
		assertThat(historico).singleElement().satisfies(e -> {
			assertThat(e.tipoEvento()).isEqualTo("CRIACAO");
			assertThat(e.statusAnterior()).isNull();
			assertThat(e.statusNovo()).isEqualTo("PENDENTE");
			assertThat(e.origem()).isEqualTo("USUARIO");
			assertThat(e.dataAlteracao()).isNotNull();
			assertThat(e.alteracoes()).isNull();
		});
	}

	@Test
	void criaDespesaPendenteEPagas() {
		assertThat(criar(despesaPendente("1500.00")).tipo()).isEqualTo(TipoLancamento.DESPESA);

		LancamentoResponse paga = criar(despesaPaga("300.00"));
		assertThat(paga.status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(paga.dataPagamento()).isEqualTo(hoje());
		assertThat(paga.formaPagamento()).isEqualTo(FormaPagamento.DINHEIRO);
		assertThat(paga.dataVencimento()).isNull();

		LancamentoResponse receitaPaga = criar(receitaPaga("50.00"));
		assertThat(receitaPaga.status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(service.historico(receitaPaga.id())).singleElement()
				.satisfies(e -> assertThat(e.statusNovo()).isEqualTo("PAGO"));
	}

	@Test
	void pagoAceitaVencimentoOpcionalETodasAsFormasDePagamento() {
		LancamentoRequest comVencimento = comData(receitaPaga("10.00"), hoje().minusDays(3), hoje());
		assertThat(criar(comVencimento).dataVencimento()).isEqualTo(hoje().minusDays(3));

		for (FormaPagamento forma : FormaPagamento.values()) {
			assertThat(criar(comForma(receitaPaga("10.00"), forma)).formaPagamento()).isEqualTo(forma);
		}
	}

	@Test
	void pendenteExigeVencimentoENaoAceitaDadosDePagamento() {
		assertThatThrownBy(() -> criar(comData(receitaPendente("10.00"), null, null)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comData(receitaPendente("10.00"), hoje(), hoje())))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comForma(receitaPendente("10.00"), FormaPagamento.PIX)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(contarLancamentos()).isZero();
		assertThat(contarHistorico()).isZero();
	}

	@Test
	void pagoExigeDataEFormaDePagamento() {
		assertThatThrownBy(() -> criar(comData(receitaPaga("10.00"), null, null)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comForma(receitaPaga("10.00"), null)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(contarLancamentos()).isZero();
	}

	@Test
	void dataDePagamentoNoFuturoSegundoSaoPauloEhRejeitada() {
		assertThat(criar(comData(receitaPaga("10.00"), null, hoje())).dataPagamento()).isEqualTo(hoje());
		assertThat(criar(comData(receitaPaga("10.00"), null, hoje().minusDays(30))).dataPagamento())
				.isEqualTo(hoje().minusDays(30));

		assertThatThrownBy(() -> criar(comData(receitaPaga("10.00"), null, hoje().plusDays(1))))
				.isInstanceOf(LancamentoInvalidoException.class).hasMessageContaining("futuro");
		assertThat(contarLancamentos()).isEqualTo(2);
	}

	@Test
	void estornoECanceladoNaoPodemSerCriadosPelaApi() {
		LancamentoRequest base = receitaPendente("10.00");
		assertThatThrownBy(() -> criar(new LancamentoRequest(TipoLancamento.ESTORNO, null, receitaAna, "x",
				bd("10.00"), hoje(), null, null, null, null, null))).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(new LancamentoRequest(TipoLancamento.RECEITA, StatusLancamento.CANCELADO,
				receitaAna, "x", bd("10.00"), hoje(), null, null, null, null, null)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(base).isNotNull();
		assertThat(contarLancamentos()).isZero();
	}

	@Test
	void categoriaPrecisaSerDaUsuariaDoMesmoTipoEAtiva() {
		assertThatThrownBy(() -> criar(comCategoria(receitaPendente("10.00"), receitaBia)))
				.isInstanceOf(CategoriaNaoEncontradaException.class);
		assertThatThrownBy(() -> criar(comCategoria(receitaPendente("10.00"), Long.MAX_VALUE)))
				.isInstanceOf(CategoriaNaoEncontradaException.class);
		assertThatThrownBy(() -> criar(comCategoria(receitaPendente("10.00"), despesaAna)))
				.isInstanceOf(LancamentoInvalidoException.class).hasMessageContaining("tipo");
		assertThatThrownBy(() -> criar(comCategoria(despesaPendente("10.00"), receitaAna)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comCategoria(receitaPendente("10.00"), receitaInativaAna)))
				.isInstanceOf(LancamentoInvalidoException.class).hasMessageContaining("inativa");
		assertThat(contarLancamentos()).isZero();
	}

	@Test
	void receitaAvulsaPodeTerClienteOpcional() {
		LancamentoResponse semCliente = criar(receitaPendente("10.00"));
		assertThat(semCliente.clienteId()).isNull();
		assertThat(semCliente.agendamentoId()).isNull();

		LancamentoResponse comCliente = criar(comCliente(receitaPendente("10.00"), clienteAna.getId()));
		assertThat(comCliente.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(comCliente.clienteNome()).isEqualTo("Carla");

		assertThatThrownBy(() -> criar(comCliente(receitaPendente("10.00"), clienteBia.getId())))
				.isInstanceOf(ReferenciaNaoEncontradaException.class);
		assertThatThrownBy(() -> criar(comCliente(receitaPendente("10.00"), Long.MAX_VALUE)))
				.isInstanceOf(ReferenciaNaoEncontradaException.class);
	}

	@Test
	void receitaDeAgendamentoDerivaOClienteSemArmazenarCliente() {
		LancamentoResponse criado = criar(comAgendamento(receitaPendente("40.00"), agendamento));

		assertThat(criado.agendamentoId()).isEqualTo(agendamento);
		assertThat(criado.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(criado.clienteNome()).isEqualTo("Carla");
		assertThat(jdbc.queryForObject("SELECT cliente_id FROM lancamento_financeiro WHERE id = ?", Long.class,
				criado.id())).isNull();
		assertThatThrownBy(() -> criar(comCliente(comAgendamento(receitaPendente("10.00"), agendamento),
				clienteAna.getId()))).isInstanceOf(LancamentoInvalidoException.class);
	}

	@Test
	void despesaNaoAceitaClienteNemAgendamento() {
		assertThatThrownBy(() -> criar(comAgendamento(despesaPendente("10.00"), agendamento)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comCliente(despesaPendente("10.00"), clienteAna.getId())))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> criar(comAgendamento(despesaPaga("10.00"), agendamento)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(contarLancamentos()).isZero();
	}

	@Test
	void agendamentoDeOutraUsuariaOuInexistenteEhNaoEncontrado() {
		autenticarComo(bia);
		Long deBia = agendamentoDeBia();
		autenticarComo(ana);

		assertThatThrownBy(() -> criar(comAgendamento(receitaPendente("10.00"), deBia)))
				.isInstanceOf(ReferenciaNaoEncontradaException.class);
		assertThatThrownBy(() -> criar(comAgendamento(receitaPendente("10.00"), Long.MAX_VALUE)))
				.isInstanceOf(ReferenciaNaoEncontradaException.class);
	}

	private Long agendamentoDeBia() {
		var servicoBia = criarServico(bia, "Hora", "50.00");
		return agendamentoService.criar(new com.belagest.BelaGest.agendamento.AgendamentoComando(clienteBia.getId(),
				LocalDate.now(FUSO).plusDays(40).atTime(10, 0).atZone(FUSO).toInstant(),
				List.of(servicoBia.getId()), null)).id();
	}

	@Test
	void agendamentoCanceladoNaoRecebeReceitasMasOsDemaisStatusSim() {
		Long confirmado = novoAgendamento(31);
		agendamentoService.confirmar(confirmado);
		Long concluido = novoAgendamento(32);
		agendamentoService.confirmar(concluido);
		agendamentoService.concluir(concluido);
		Long cancelado = novoAgendamento(33);
		agendamentoService.cancelar(cancelado, null, UUID.randomUUID());

		assertThat(criar(comAgendamento(receitaPendente("10.00"), agendamento)).id()).isNotNull();
		assertThat(criar(comAgendamento(receitaPendente("10.00"), confirmado)).id()).isNotNull();
		assertThat(criar(comAgendamento(receitaPaga("10.00"), concluido)).id()).isNotNull();
		assertThatThrownBy(() -> criar(comAgendamento(receitaPendente("10.00"), cancelado)))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> criar(comAgendamento(receitaPaga("10.00"), cancelado)))
				.isInstanceOf(LancamentoConflitoException.class);
	}

	// ------------------------------------------------------------------ saldo do agendamento

	@Test
	void pagamentoDiretoNaoPodeExcederOSaldoRestante() {
		criar(comAgendamento(receitaPaga("100.00"), agendamento));

		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
		assertThatThrownBy(() -> criar(comAgendamento(receitaPaga("0.01"), agendamento)))
				.isInstanceOf(LancamentoConflitoException.class).hasMessageContaining("saldo");
		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
		assertThat(contarLancamentos()).isEqualTo(1);
		assertThat(contarHistorico()).isEqualTo(1);
	}

	@Test
	void valorMaiorQueOTotalDoAgendamentoEhRejeitadoNoPrimeiroPagamento() {
		assertThatThrownBy(() -> criar(comAgendamento(receitaPaga("100.01"), agendamento)))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThat(contarLancamentos()).isZero();
	}

	@Test
	void pagamentosParciaisSaoPermitidosAteOTotal() {
		criar(comAgendamento(receitaPaga("30.00"), agendamento));
		criar(comAgendamento(receitaPaga("45.50"), agendamento));
		criar(comAgendamento(receitaPaga("24.50"), agendamento));

		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
		assertThatThrownBy(() -> criar(comAgendamento(receitaPaga("0.01"), agendamento)))
				.isInstanceOf(LancamentoConflitoException.class);
	}

	@Test
	void receitaPendenteNaoReduzOSaldoNemExigeVerificacao() {
		criar(comAgendamento(receitaPendente("500.00"), agendamento)); // acima do total: permitido
		criar(comAgendamento(receitaPendente("80.00"), agendamento));

		assertThat(criar(comAgendamento(receitaPaga("100.00"), agendamento)).status())
				.isEqualTo(StatusLancamento.PAGO);
	}

	@Test
	void estornosPagosDevolvemSaldoDoAgendamento() {
		LancamentoResponse paga = criar(comAgendamento(receitaPaga("100.00"), agendamento));
		estorno(paga.id(), "30.00");

		assertThat(criar(comAgendamento(receitaPaga("30.00"), agendamento)).valor()).isEqualByComparingTo("30.00");
		assertThatThrownBy(() -> criar(comAgendamento(receitaPaga("0.01"), agendamento)))
				.isInstanceOf(LancamentoConflitoException.class);
	}

	@Test
	void despesaESaldoIndependem() {
		criar(comAgendamento(receitaPaga("100.00"), agendamento));

		assertThat(criar(despesaPaga("9999.00")).status()).isEqualTo(StatusLancamento.PAGO);
	}

	// ------------------------------------------------------------------ pagamento de pendentes

	@Test
	void registraPagamentoDePendenteComHistoricoDeTransicao() {
		LancamentoResponse pendente = criar(receitaPendente("40.00"));

		LancamentoResponse paga = service.pagar(pendente.id(),
				new PagamentoRequest(hoje().minusDays(1), FormaPagamento.CARTAO_CREDITO), UUID.randomUUID()).lancamento();

		assertThat(paga.status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(paga.dataPagamento()).isEqualTo(hoje().minusDays(1));
		assertThat(paga.formaPagamento()).isEqualTo(FormaPagamento.CARTAO_CREDITO);
		assertThat(paga.dataVencimento()).isEqualTo(hoje().plusDays(5));
		assertThat(service.historico(pendente.id())).extracting(HistoricoResponse::tipoEvento)
				.containsExactly("CRIACAO", "TRANSICAO_STATUS");
		HistoricoResponse transicao = service.historico(pendente.id()).get(1);
		assertThat(transicao.statusAnterior()).isEqualTo("PENDENTE");
		assertThat(transicao.statusNovo()).isEqualTo("PAGO");
	}

	@Test
	void pagamentoComDataFuturaOuLancamentoNaoPendenteEhRejeitado() {
		Long pendente = criar(receitaPendente("40.00")).id();

		assertThatThrownBy(() -> service.pagar(pendente,
				new PagamentoRequest(hoje().plusDays(1), FormaPagamento.PIX), null))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThat(statusNoBanco(pendente)).isEqualTo("PENDENTE");

		pagar(pendente);
		assertThatThrownBy(() -> pagar(pendente)).isInstanceOf(LancamentoConflitoException.class);

		Long cancelado = criar(receitaPendente("10.00")).id();
		service.cancelar(cancelado, null);
		assertThatThrownBy(() -> pagar(cancelado)).isInstanceOf(LancamentoConflitoException.class);
		assertThat(statusNoBanco(cancelado)).isEqualTo("CANCELADO");
	}

	@Test
	void pagarPendenteRevalidaOSaldoDoAgendamento() {
		Long primeira = criar(comAgendamento(receitaPendente("80.00"), agendamento)).id();
		Long segunda = criar(comAgendamento(receitaPendente("80.00"), agendamento)).id();

		pagar(primeira);
		assertThatThrownBy(() -> pagar(segunda)).isInstanceOf(LancamentoConflitoException.class)
				.hasMessageContaining("saldo");

		assertThat(statusNoBanco(segunda)).isEqualTo("PENDENTE");
		assertThat(totalPago(agendamento)).isEqualByComparingTo("80.00");
		// Reduzindo o valor pendente, o pagamento passa a caber
		service.editar(segunda, edicao("Atendimento", "20.00", hoje().plusDays(5), receitaAna));
		assertThat(pagar(segunda).status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
	}

	@Test
	void pagamentosParciaisEmLancamentosSeparados() {
		Long a = criar(comAgendamento(receitaPendente("60.00"), agendamento)).id();
		Long b = criar(comAgendamento(receitaPendente("40.00"), agendamento)).id();

		pagar(a);
		pagar(b);

		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
	}

	@Test
	void pagarReceitaDeAgendamentoCanceladoEhRejeitado() {
		Long pendente = criar(comAgendamento(receitaPendente("40.00"), agendamento)).id();
		agendamentoService.cancelar(agendamento, null, UUID.randomUUID());

		assertThatThrownBy(() -> pagar(pendente)).isInstanceOf(LancamentoConflitoException.class);

		assertThat(statusNoBanco(pendente)).isEqualTo("CANCELADO");
	}

	@Test
	void pagarDespesaPendenteNaoUsaSaldoDeAgendamento() {
		Long despesa = criar(despesaPendente("700.00")).id();

		assertThat(pagar(despesa).status()).isEqualTo(StatusLancamento.PAGO);
	}

	// ------------------------------------------------------------------ edição de pendentes

	@Test
	void editaPendenteERegistraValoresAnterioresENovosNoHistorico() {
		Long outraCategoria = categoria(ana, "Produtos", "RECEITA", true);
		Long id = criar(receitaPendente("40.00")).id();

		LancamentoResponse editado = service.editar(id, new LancamentoEdicaoRequest("Novo atendimento",
				bd("55.25"), hoje().plusDays(9), outraCategoria, "  obs  ", clienteAna.getId(), null, null));

		assertThat(editado.descricao()).isEqualTo("Novo atendimento");
		assertThat(editado.valor()).isEqualByComparingTo("55.25");
		assertThat(editado.dataVencimento()).isEqualTo(hoje().plusDays(9));
		assertThat(editado.categoriaId()).isEqualTo(outraCategoria);
		assertThat(editado.categoriaNome()).isEqualTo("Produtos");
		assertThat(editado.observacoes()).isEqualTo("obs");
		assertThat(editado.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(editado.status()).isEqualTo(StatusLancamento.PENDENTE);

		HistoricoResponse evento = service.historico(id).get(1);
		assertThat(evento.tipoEvento()).isEqualTo("EDICAO");
		assertThat(evento.statusAnterior()).isEqualTo("PENDENTE");
		assertThat(evento.statusNovo()).isEqualTo("PENDENTE");
		assertThat(evento.origem()).isEqualTo("USUARIO");
		assertThat(evento.alteracoes().get("descricao").get("de").asString()).isEqualTo("Atendimento");
		assertThat(evento.alteracoes().get("descricao").get("para").asString()).isEqualTo("Novo atendimento");
		assertThat(evento.alteracoes().get("valor").get("de").asString()).isEqualTo("40.00");
		assertThat(evento.alteracoes().get("valor").get("para").asString()).isEqualTo("55.25");
		assertThat(evento.alteracoes().get("categoriaId").get("de").asLong()).isEqualTo(receitaAna);
		assertThat(evento.alteracoes().get("categoriaId").get("para").asLong()).isEqualTo(outraCategoria);
		assertThat(evento.alteracoes().get("observacoes").get("de").isNull()).isTrue();
		assertThat(evento.alteracoes().get("clienteId").get("para").asLong()).isEqualTo(clienteAna.getId());
	}

	@Test
	void apenasOsCamposAlteradosEntramNoHistoricoESemMudancaNaoHaEvento() {
		Long id = criar(receitaPendente("40.00")).id();

		service.editar(id, edicao("Atendimento", "41.00", hoje().plusDays(5), receitaAna));
		assertThat(service.historico(id).get(1).alteracoes().propertyNames()).containsExactly("valor");

		service.editar(id, edicao("Atendimento", "41.00", hoje().plusDays(5), receitaAna));
		assertThat(service.historico(id)).hasSize(2);
	}

	@Test
	void validacoesDaEdicao() {
		Long id = criar(receitaPendente("40.00")).id();
		Long despesa = criar(despesaPendente("40.00")).id();

		assertThatThrownBy(() -> service.editar(id, edicao("x", "10.00", hoje(), despesaAna)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.editar(id, edicao("x", "10.00", hoje(), receitaInativaAna)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.editar(id, edicao("x", "10.00", hoje(), receitaBia)))
				.isInstanceOf(CategoriaNaoEncontradaException.class);
		assertThatThrownBy(() -> service.editar(id, new LancamentoEdicaoRequest("x", bd("10.00"), hoje(),
				receitaAna, null, clienteBia.getId(), null, null))).isInstanceOf(ReferenciaNaoEncontradaException.class);
		assertThatThrownBy(() -> service.editar(despesa, new LancamentoEdicaoRequest("x", bd("10.00"), hoje(),
				despesaAna, null, clienteAna.getId(), null, null))).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.editar(id, new LancamentoEdicaoRequest("x", bd("10.00"), hoje(),
				receitaAna, null, null, TipoLancamento.DESPESA, null))).isInstanceOf(LancamentoInvalidoException.class);

		assertThat(service.buscar(id).descricao()).isEqualTo("Atendimento");
		assertThat(service.historico(id)).hasSize(1);
	}

	@Test
	void agendamentoNaoPodeSerAlteradoNemClienteDefinidoEmReceitaDeAgendamento() {
		Long id = criar(comAgendamento(receitaPendente("40.00"), agendamento)).id();
		Long outro = novoAgendamento(35);

		assertThatThrownBy(() -> service.editar(id, new LancamentoEdicaoRequest("x", bd("10.00"), hoje(),
				receitaAna, null, null, null, outro))).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.editar(id, new LancamentoEdicaoRequest("x", bd("10.00"), hoje(),
				receitaAna, null, clienteAna.getId(), null, null))).isInstanceOf(LancamentoInvalidoException.class);
		// Informar o mesmo agendamento é aceito
		assertThat(service.editar(id, new LancamentoEdicaoRequest("novo", bd("10.00"), hoje(), receitaAna, null,
				null, TipoLancamento.RECEITA, agendamento)).agendamentoId()).isEqualTo(agendamento);
	}

	@Test
	void lancamentosPagosECanceladosNaoPodemSerEditados() {
		Long paga = criar(receitaPaga("10.00")).id();
		Long cancelada = criar(receitaPendente("10.00")).id();
		service.cancelar(cancelada, null);

		for (Long id : List.of(paga, cancelada)) {
			assertThatThrownBy(() -> service.editar(id, edicao("Outro", "99.00", hoje(), receitaAna)))
					.isInstanceOf(LancamentoConflitoException.class);
		}
		assertThat(service.buscar(paga).descricao()).isEqualTo("Atendimento");
		assertThat(service.buscar(paga).valor()).isEqualByComparingTo("10.00");
		assertThat(service.buscar(cancelada).valor()).isEqualByComparingTo("10.00");
	}

	// ------------------------------------------------------------------ cancelamento

	@Test
	void cancelaPendenteComEPemMotivoSemExclusaoFisica() {
		Long semMotivo = criar(receitaPendente("10.00")).id();
		Long comMotivo = criar(receitaPendente("20.00")).id();

		LancamentoResponse a = service.cancelar(semMotivo, null);
		LancamentoResponse b = service.cancelar(comMotivo, new CancelamentoRequest("  Cliente desistiu  "));

		assertThat(a.status()).isEqualTo(StatusLancamento.CANCELADO);
		assertThat(a.motivoCancelamento()).isNull();
		assertThat(a.dataCancelamento()).isNotNull();
		assertThat(b.motivoCancelamento()).isEqualTo("Cliente desistiu");
		assertThat(contarLancamentos()).isEqualTo(2);
		HistoricoResponse evento = service.historico(comMotivo).get(1);
		assertThat(evento.tipoEvento()).isEqualTo("TRANSICAO_STATUS");
		assertThat(evento.statusAnterior()).isEqualTo("PENDENTE");
		assertThat(evento.statusNovo()).isEqualTo("CANCELADO");
		assertThat(evento.motivo()).isEqualTo("Cliente desistiu");
		assertThat(service.historico(semMotivo).get(1).motivo()).isNull();
	}

	@Test
	void pagosECanceladosNaoPodemSerCancelados() {
		Long paga = criar(receitaPaga("10.00")).id();
		Long cancelada = criar(receitaPendente("10.00")).id();
		service.cancelar(cancelada, null);

		assertThatThrownBy(() -> service.cancelar(paga, null)).isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> service.cancelar(cancelada, null)).isInstanceOf(LancamentoConflitoException.class);
		assertThat(statusNoBanco(paga)).isEqualTo("PAGO");
		assertThat(service.historico(cancelada)).hasSize(2);
	}

	@Test
	void cancelarPendenteDeAgendamentoLiberaOSaldoSemAlterarORecebido() {
		Long pendente = criar(comAgendamento(receitaPendente("100.00"), agendamento)).id();
		service.cancelar(pendente, null);

		assertThat(criar(comAgendamento(receitaPaga("100.00"), agendamento)).status())
				.isEqualTo(StatusLancamento.PAGO);
	}

	// ------------------------------------------------------------------ histórico

	@Test
	void historicoMostraCriacaoEdicaoETransicoesEmOrdem() {
		Long id = criar(receitaPendente("10.00")).id();
		service.editar(id, edicao("Atendimento", "12.00", hoje().plusDays(5), receitaAna));
		pagar(id);

		List<HistoricoResponse> historico = service.historico(id);

		assertThat(historico).extracting(HistoricoResponse::tipoEvento)
				.containsExactly("CRIACAO", "EDICAO", "TRANSICAO_STATUS");
		assertThat(historico).extracting(HistoricoResponse::origem).containsOnly("USUARIO");
		assertThat(historico).extracting(HistoricoResponse::dataAlteracao).doesNotContainNull().isSorted();
		assertThat(historico).extracting(HistoricoResponse::id).isSorted();
	}

	// ------------------------------------------------------------------ idempotência

	@Test
	void repetirACriacaoPagaComAMesmaChaveDevolveOOriginalSemNovoPagamento() {
		UUID chave = UUID.randomUUID();
		LancamentoRequest pedido = comAgendamento(receitaPaga("60.00"), agendamento);

		Resultado primeiro = service.criar(pedido, chave);
		Resultado repetido = service.criar(pedido, chave);

		assertThat(primeiro.repetida()).isFalse();
		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.lancamento().id()).isEqualTo(primeiro.lancamento().id());
		assertThat(contarLancamentos()).isEqualTo(1);
		assertThat(contarHistorico()).isEqualTo(1);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("60.00");
	}

	@Test
	void repeticaoContinuaIdempotenteMesmoQuandoOSaldoJaFoiConsumidoPeloOriginal() {
		UUID chave = UUID.randomUUID();
		LancamentoRequest pedido = comAgendamento(receitaPaga("100.00"), agendamento);

		Long original = service.criar(pedido, chave).lancamento().id();

		// Sem a chave o mesmo pedido excede o saldo; com ela é a mesma operação
		assertThat(service.criar(pedido, chave).lancamento().id()).isEqualTo(original);
		assertThatThrownBy(() -> service.criar(pedido, UUID.randomUUID()))
				.isInstanceOf(LancamentoConflitoException.class);
	}

	@Test
	void mesmaChaveComRequisicaoDiferenteEhConflito() {
		UUID chave = UUID.randomUUID();
		service.criar(comAgendamento(receitaPaga("30.00"), agendamento), chave);

		assertThatThrownBy(() -> service.criar(comAgendamento(receitaPaga("31.00"), agendamento), chave))
				.isInstanceOf(LancamentoConflitoException.class).hasMessageContaining("idempot");
		assertThatThrownBy(() -> service.criar(receitaPaga("30.00"), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> service.criar(comForma(comAgendamento(receitaPaga("30.00"), agendamento),
				FormaPagamento.DINHEIRO), chave)).isInstanceOf(LancamentoConflitoException.class);
		assertThat(contarLancamentos()).isEqualTo(1);
	}

	@Test
	void pagamentosParciaisLegitimosComChavesDiferentesSaoIndependentes() {
		service.criar(comAgendamento(receitaPaga("30.00"), agendamento), UUID.randomUUID());
		service.criar(comAgendamento(receitaPaga("30.00"), agendamento), UUID.randomUUID());

		assertThat(contarLancamentos()).isEqualTo(2);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("60.00");
	}

	@Test
	void chaveEhEscopadaPorUsuaria() {
		UUID chave = UUID.randomUUID();
		service.criar(receitaPaga("10.00"), chave);
		autenticarComo(bia);

		Resultado deBia = service.criar(new LancamentoRequest(TipoLancamento.RECEITA, StatusLancamento.PAGO,
				receitaBia, "Atendimento", bd("10.00"), null, hoje(), FormaPagamento.PIX, null, null, null), chave);

		assertThat(deBia.repetida()).isFalse();
		assertThat(contarLancamentos()).isEqualTo(2);
	}

	@Test
	void chaveEmCriacaoPendenteEhIgnorada() {
		UUID chave = UUID.randomUUID();
		service.criar(receitaPendente("10.00"), chave);
		service.criar(receitaPendente("10.00"), chave);

		assertThat(contarLancamentos()).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE chave_idempotencia IS NOT NULL",
				Long.class)).isZero();
	}

	@Test
	void repetirOPagamentoDePendenteComAMesmaChaveNaoPagaDeNovo() {
		UUID chave = UUID.randomUUID();
		Long id = criar(comAgendamento(receitaPendente("100.00"), agendamento)).id();

		Resultado primeiro = service.pagar(id, pagamento(), chave);
		Resultado repetido = service.pagar(id, pagamento(), chave);

		assertThat(primeiro.repetida()).isFalse();
		assertThat(repetido.repetida()).isTrue();
		assertThat(repetido.lancamento().status()).isEqualTo(StatusLancamento.PAGO);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("100.00");
		assertThat(service.historico(id)).extracting(HistoricoResponse::tipoEvento)
				.containsExactly("CRIACAO", "TRANSICAO_STATUS");
	}

	@Test
	void chaveDePagamentoReutilizadaComOutroPagamentoOuOutroLancamentoEhConflito() {
		UUID chave = UUID.randomUUID();
		Long a = criar(receitaPendente("10.00")).id();
		Long b = criar(receitaPendente("10.00")).id();
		service.pagar(a, pagamento(), chave);

		assertThatThrownBy(() -> service.pagar(b, pagamento(), chave)).isInstanceOf(LancamentoConflitoException.class);
		assertThatThrownBy(() -> service.pagar(a, new PagamentoRequest(hoje(), FormaPagamento.DINHEIRO), chave))
				.isInstanceOf(LancamentoConflitoException.class);
		assertThat(statusNoBanco(b)).isEqualTo("PENDENTE");
	}

	@Test
	void semChaveNaoHaProtecaoContraRepeticaoMasOEstadoImpedeOSegundoPagamentoDoMesmoLancamento() {
		Long id = criar(receitaPendente("10.00")).id();
		pagar(id);

		assertThatThrownBy(() -> pagar(id)).isInstanceOf(LancamentoConflitoException.class);
	}

	// ------------------------------------------------------------------ isolamento

	@Test
	void outraUsuariaNaoEnxergaNemAlteraLancamentosAlheios() {
		Long id = criar(receitaPendente("10.00")).id();
		criar(receitaPendente("20.00"));
		autenticarComo(bia);

		assertThatThrownBy(() -> service.buscar(id)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.historico(id)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.editar(id, edicao("x", "1.00", hoje(), receitaBia)))
				.isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> pagar(id)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.cancelar(id, null)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.buscar(Long.MAX_VALUE)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.buscar(0L)).isInstanceOf(LancamentoNaoEncontradoException.class);
		assertThat(service.listar(filtroVazio(), 0, 20).totalElementos()).isZero();
		assertThat(statusNoBanco(id)).isEqualTo("PENDENTE");
	}

	// ------------------------------------------------------------------ listagem

	private static LancamentoFiltro filtroVazio() {
		return new LancamentoFiltro(null, null, null, null, null, null, null, null, null);
	}

	@Test
	void listaComFiltrosCombinaveisEPaginacao() {
		Long receita = criar(comAgendamento(receitaPendente("10.00"), agendamento)).id();
		Long paga = criar(receitaPaga("20.00")).id();
		Long avulsa = criar(comCliente(receitaPendente("30.00"), clienteAna.getId())).id();
		Long despesa = criar(despesaPendente("40.00")).id();
		service.cancelar(criar(despesaPendente("50.00")).id(), null);

		assertThat(service.listar(filtroVazio(), 0, 20).totalElementos()).isEqualTo(5);
		assertThat(ids(new LancamentoFiltro(TipoLancamento.DESPESA, null, null, null, null, null, null, null, null)))
				.hasSize(2).contains(despesa);
		assertThat(ids(new LancamentoFiltro(null, StatusLancamento.PAGO, null, null, null, null, null, null, null)))
				.containsExactly(paga);
		assertThat(ids(new LancamentoFiltro(null, StatusLancamento.CANCELADO, null, null, null, null, null, null,
				null))).hasSize(1);
		assertThat(ids(new LancamentoFiltro(null, null, despesaAna, null, null, null, null, null, null))).hasSize(2);
		assertThat(ids(new LancamentoFiltro(null, null, null, null, agendamento, null, null, null, null)))
				.containsExactly(receita);
		// Cliente derivado do agendamento e cliente avulso
		assertThat(ids(new LancamentoFiltro(null, null, null, clienteAna.getId(), null, null, null, null, null)))
				.containsExactlyInAnyOrder(receita, avulsa);
		assertThat(ids(new LancamentoFiltro(null, null, null, clienteBia.getId(), null, null, null, null, null)))
				.isEmpty();
		assertThat(ids(new LancamentoFiltro(null, null, null, null, null, hoje().plusDays(5), hoje().plusDays(5),
				null, null))).hasSize(4);
		assertThat(ids(new LancamentoFiltro(null, null, null, null, null, hoje().plusDays(6), null, null, null)))
				.isEmpty();
		assertThat(ids(new LancamentoFiltro(null, null, null, null, null, null, null, hoje(), hoje())))
				.containsExactly(paga);
		assertThat(ids(new LancamentoFiltro(null, null, null, null, null, null, null, hoje().plusDays(1), null)))
				.isEmpty();

		PaginaResponse<LancamentoResponse> pagina = service.listar(filtroVazio(), 1, 2);
		assertThat(pagina.conteudo()).hasSize(2);
		assertThat(pagina.totalElementos()).isEqualTo(5);
		assertThat(pagina.totalPaginas()).isEqualTo(3);
		assertThat(pagina.pagina()).isEqualTo(1);
		assertThat(service.listar(filtroVazio(), 2, 2).conteudo()).hasSize(1);
		assertThat(pagina.conteudo().get(0).categoriaNome()).isNotNull();
	}

	private List<Long> ids(LancamentoFiltro filtro) {
		return service.listar(filtro, 0, 100).conteudo().stream().map(LancamentoResponse::id).toList();
	}

	@Test
	void listagemRejeitaPaginacaoEIntervalosInvalidos() {
		assertThatThrownBy(() -> service.listar(filtroVazio(), -1, 20)).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.listar(filtroVazio(), 0, 0)).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.listar(filtroVazio(), 0, 101)).isInstanceOf(LancamentoInvalidoException.class);
		assertThat(service.listar(filtroVazio(), 0, 100).conteudo()).isEmpty();
		assertThatThrownBy(() -> service.listar(new LancamentoFiltro(null, null, null, null, null, hoje(),
				hoje().minusDays(1), null, null), 0, 20)).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.listar(new LancamentoFiltro(null, null, null, null, null, null, null,
				hoje(), hoje().minusDays(1)), 0, 20)).isInstanceOf(LancamentoInvalidoException.class);
	}

	// ------------------------------------------------------------------ concorrência

	@Test
	void pagamentosSimultaneosDeUmMesmoAgendamentoNuncaExcedemOTotal() throws Exception {
		List<Long> pendentes = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			pendentes.add(criar(comAgendamento(receitaPendente("40.00"), agendamento)).id());
		}
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<LancamentoResponse>> futuros = new ArrayList<>();
		for (Long id : pendentes) {
			futuros.add(como(ana, () -> {
				largada.await();
				return pagar(id);
			}));
		}
		largada.countDown();

		int sucessos = 0;
		int conflitos = 0;
		for (Future<LancamentoResponse> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(LancamentoConflitoException.class);
				conflitos++;
			}
		}

		assertThat(sucessos).isEqualTo(2);
		assertThat(conflitos).isEqualTo(4);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("80.00");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE status = 'PENDENTE'",
				Long.class)).isEqualTo(4);
	}

	@Test
	void criacoesPagasSimultaneasDeUmMesmoAgendamentoRespeitamOSaldo() throws Exception {
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<LancamentoResponse>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return criar(comAgendamento(receitaPaga("30.00"), agendamento));
			}));
		}
		largada.countDown();

		int sucessos = 0;
		for (Future<LancamentoResponse> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(LancamentoConflitoException.class);
			}
		}

		assertThat(sucessos).isEqualTo(3);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("90.00");
	}

	@Test
	void requisicoesSimultaneasComAMesmaChaveGeramUmUnicoPagamento() throws Exception {
		UUID chave = UUID.randomUUID();
		LancamentoRequest pedido = comAgendamento(receitaPaga("70.00"), agendamento);
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<Resultado>> futuros = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return service.criar(pedido, chave);
			}));
		}
		largada.countDown();

		long originais = 0;
		Long id = null;
		for (Future<Resultado> futuro : futuros) {
			Resultado resultado = aguardar(futuro);
			originais += resultado.repetida() ? 0 : 1;
			id = id == null ? resultado.lancamento().id() : id;
			assertThat(resultado.lancamento().id()).isEqualTo(id);
		}

		assertThat(originais).isEqualTo(1);
		assertThat(contarLancamentos()).isEqualTo(1);
		assertThat(totalPago(agendamento)).isEqualByComparingTo("70.00");
	}

	@Test
	void pagamentoSimultaneoDoMesmoLancamentoPendenteAconteceUmaVez() throws Exception {
		Long id = criar(receitaPendente("10.00")).id();
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<LancamentoResponse>> futuros = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			futuros.add(como(ana, () -> {
				largada.await();
				return pagar(id);
			}));
		}
		largada.countDown();

		int sucessos = 0;
		for (Future<LancamentoResponse> futuro : futuros) {
			try {
				aguardar(futuro);
				sucessos++;
			}
			catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(LancamentoConflitoException.class);
			}
		}

		assertThat(sucessos).isEqualTo(1);
		assertThat(service.historico(id)).extracting(HistoricoResponse::tipoEvento)
				.containsExactly("CRIACAO", "TRANSICAO_STATUS");
	}

	@Test
	void reducaoDoTotalDoAgendamentoRecusadaPorReceitaPagaViaLancamento() {
		criar(comAgendamento(receitaPaga("100.00"), agendamento));
		var servicoB = criarServico(ana, "Extra", "50.00");
		// A proteção do agendamento enxerga o valor recebido pelos lançamentos criados pela API
		assertThatThrownBy(() -> agendamentoService.atualizar(agendamento,
				new com.belagest.BelaGest.agendamento.AgendamentoComando(clienteAna.getId(),
						LocalDate.now(FUSO).plusDays(30).atTime(10, 0).atZone(FUSO).toInstant(),
						List.of(servicoB.getId()), null)))
				.isInstanceOf(com.belagest.BelaGest.agendamento.AgendamentoTotalAbaixoDoRecebidoException.class);
	}

	@Test
	void valoresMonetariosSaoPreservadosComDuasCasas() {
		LancamentoResponse criado = criar(receitaPendente("1234.5"));

		assertThat(criado.valor()).isEqualTo(new BigDecimal("1234.50"));
		assertThat(service.buscar(criado.id()).valor().scale()).isEqualTo(2);
	}
}
