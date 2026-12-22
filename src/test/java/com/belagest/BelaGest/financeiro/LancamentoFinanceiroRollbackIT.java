package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.belagest.BelaGest.financeiro.dto.CancelamentoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoEdicaoRequest;
import com.belagest.BelaGest.financeiro.dto.PagamentoRequest;

/**
 * Atomicidade: se o registro do histórico falha depois da escrita do lançamento, a transação
 * inteira é desfeita e nada fica gravado.
 */
class LancamentoFinanceiroRollbackIT extends LancamentoITBase {

	@MockitoSpyBean
	private LancamentoConsultas consultas;

	private void falharAoRegistrarHistorico() {
		doThrow(new IllegalStateException("falha simulada no histórico")).when(consultas)
				.registrarEvento(any(), any(), any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void falhaNoHistoricoDesfazACriacaoDoLancamentoPago() {
		falharAoRegistrarHistorico();

		assertThatThrownBy(() -> service.criar(comAgendamento(receitaPaga("40.00"), agendamento), UUID.randomUUID()))
				.isInstanceOf(IllegalStateException.class);

		assertThat(contarLancamentos()).isZero();
		assertThat(contarHistorico()).isZero();
		assertThat(totalPago(agendamento)).isEqualByComparingTo("0");
	}

	@Test
	void falhaNoHistoricoDesfazOPagamento() {
		Long id = service.criar(comAgendamento(receitaPendente("40.00"), agendamento), UUID.randomUUID()).lancamento().id();
		long eventos = contarHistorico();
		falharAoRegistrarHistorico();

		assertThatThrownBy(() -> service.pagar(id, new PagamentoRequest(hoje(), FormaPagamento.PIX), UUID.randomUUID()))
				.isInstanceOf(IllegalStateException.class);

		assertThat(statusNoBanco(id)).isEqualTo("PENDENTE");
		assertThat(jdbc.queryForMap("SELECT data_pagamento, forma_pagamento, chave_idempotencia FROM lancamento_financeiro WHERE id = ?", id))
				.containsEntry("data_pagamento", null).containsEntry("forma_pagamento", null)
				.containsEntry("chave_idempotencia", null);
		assertThat(contarHistorico()).isEqualTo(eventos);
	}

	@Test
	void falhaNoHistoricoDesfazOCancelamento() {
		Long id = service.criar(receitaPendente("40.00"), UUID.randomUUID()).lancamento().id();
		falharAoRegistrarHistorico();

		assertThatThrownBy(() -> service.cancelar(id, new CancelamentoRequest("motivo")))
				.isInstanceOf(IllegalStateException.class);

		assertThat(statusNoBanco(id)).isEqualTo("PENDENTE");
		assertThat(jdbc.queryForMap("SELECT motivo_cancelamento, data_cancelamento FROM lancamento_financeiro WHERE id = ?", id))
				.containsEntry("motivo_cancelamento", null).containsEntry("data_cancelamento", null);
	}

	@Test
	void falhaNoHistoricoDesfazAEdicao() {
		Long id = service.criar(receitaPendente("40.00"), UUID.randomUUID()).lancamento().id();
		falharAoRegistrarHistorico();

		assertThatThrownBy(() -> service.editar(id, new LancamentoEdicaoRequest("Outro", bd("99.00"),
				hoje().plusDays(9), receitaAna, "obs", null, null, null))).isInstanceOf(IllegalStateException.class);

		var linha = jdbc.queryForMap("SELECT descricao, valor, observacoes FROM lancamento_financeiro WHERE id = ?", id);
		assertThat(linha.get("descricao")).isEqualTo("Atendimento");
		assertThat((BigDecimal) linha.get("valor")).isEqualByComparingTo("40.00");
		assertThat(linha.get("observacoes")).isNull();
	}

	@Test
	void rejeicoesDeNegocioNaoDeixamLancamentoNemHistorico() {
		assertThatThrownBy(() -> service.criar(comAgendamento(receitaPaga("101.00"), agendamento), UUID.randomUUID()))
				.isInstanceOf(LancamentoConflitoException.class);

		assertThat(contarLancamentos()).isZero();
		assertThat(contarHistorico()).isZero();
	}
}
