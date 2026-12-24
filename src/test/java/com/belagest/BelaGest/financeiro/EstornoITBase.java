package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

import com.belagest.BelaGest.financeiro.dto.CorrecaoRequest;
import com.belagest.BelaGest.financeiro.dto.EstornoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;

/** Apoio dos ITs de estorno, correção e cancelamento: PostgreSQL real, usuária Ana autenticada. */
abstract class EstornoITBase extends LancamentoITBase {

	@Autowired
	protected EstornoService estornoService;

	/** Receita paga de {@code valor} no agendamento padrão (total 100.00), em PIX, hoje. */
	protected Long pagaNoAgendamento(String valor) {
		return pagaNoAgendamento(agendamento, valor);
	}

	protected Long pagaNoAgendamento(Long agendamentoId, String valor) {
		return service.criar(comAgendamento(receitaPaga(valor), agendamentoId), UUID.randomUUID())
				.lancamento().id();
	}

	/** Receita paga avulsa (sem agendamento) da cliente da Ana. */
	protected Long pagaAvulsa(String valor) {
		return service.criar(comCliente(receitaPaga(valor), clienteAna.getId()), UUID.randomUUID())
				.lancamento().id();
	}

	protected static EstornoRequest pedido(String valor) {
		return new EstornoRequest(bd(valor), hoje(), FormaPagamento.DINHEIRO);
	}

	protected static CorrecaoRequest correcao(String valor) {
		return new CorrecaoRequest(bd(valor), hoje(), FormaPagamento.TRANSFERENCIA);
	}

	protected LancamentoResponse estornar(Long receitaId, String valor) {
		return estornoService.estornar(receitaId, pedido(valor), UUID.randomUUID()).lancamento();
	}

	protected LancamentoResponse corrigir(Long estornoId, String valor) {
		return estornoService.corrigir(estornoId, correcao(valor), UUID.randomUUID()).lancamento();
	}

	protected long contarEstornos() {
		return jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE tipo = 'ESTORNO'", Long.class);
	}

	protected long contarOperacoesIdempotentes() {
		return jdbc.queryForObject("SELECT count(*) FROM operacao_idempotente", Long.class);
	}

	protected Map<String, Object> linha(Long id) {
		return jdbc.queryForMap("SELECT * FROM lancamento_financeiro WHERE id = ?", id);
	}

	protected List<Map<String, Object>> eventos(Long lancamentoId) {
		return jdbc.queryForList("""
				SELECT tipo_evento, status_anterior, status_novo, origem, motivo
				FROM lancamento_status_historico WHERE lancamento_id = ? ORDER BY id""", lancamentoId);
	}

	protected List<Map<String, Object>> historicoDoAgendamento(Long agendamentoId) {
		return jdbc.queryForList("""
				SELECT status_anterior, status_novo, motivo FROM agendamento_status_historico
				WHERE agendamento_id = ? ORDER BY id""", agendamentoId);
	}

	/** Receitas pagas do agendamento menos os estornos dessas receitas, direto no banco. */
	protected BigDecimal liquido(Long agendamentoId) {
		return jdbc.queryForObject("""
				SELECT coalesce((SELECT sum(valor) FROM lancamento_financeiro
				                 WHERE agendamento_id = ? AND tipo = 'RECEITA' AND status = 'PAGO'), 0)
				     - coalesce((SELECT sum(e.valor) FROM lancamento_financeiro e
				                 JOIN lancamento_financeiro o ON o.id = e.origem_id
				                 WHERE o.agendamento_id = ? AND e.tipo = 'ESTORNO'), 0)""",
				BigDecimal.class, agendamentoId, agendamentoId);
	}

	protected static LocalDate ontem() {
		return hoje().minusDays(1);
	}
}
