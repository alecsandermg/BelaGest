package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/**
 * Apoio aos ITs de saldo: insere lançamentos financeiros diretamente no banco (o módulo
 * financeiro ainda não tem API de escrita) e os remove antes da limpeza da base de agenda.
 */
abstract class SaldoITBase extends AgendamentoITBase {

	protected Long categoriaAna;
	protected Long categoriaBia;

	@BeforeEach
	void prepararFinanceiro() {
		categoriaAna = categoria(ana.getId());
		categoriaBia = categoria(bia.getId());
	}

	// Executa antes da limpeza da superclasse: lançamentos referenciam agendamentos e usuárias
	@AfterEach
	void limparFinanceiro() {
		for (Long usuarioId : new Long[] { ana.getId(), bia.getId() }) {
			jdbc.update("DELETE FROM lancamento_status_historico WHERE usuario_id = ?", usuarioId);
			jdbc.update("DELETE FROM lancamento_financeiro WHERE usuario_id = ?", usuarioId);
			jdbc.update("DELETE FROM categoria_financeira WHERE usuario_id = ?", usuarioId);
		}
	}

	private Long categoria(Long usuarioId) {
		return jdbc.queryForObject("""
				INSERT INTO categoria_financeira (usuario_id, nome, tipo) VALUES (?, 'Serviços', 'RECEITA')
				RETURNING id""", Long.class, usuarioId);
	}

	protected Long receitaPaga(Long agendamentoId, String valor) {
		return receita(ana, categoriaAna, agendamentoId, "PAGO", valor);
	}

	protected Long receitaPendente(Long agendamentoId, String valor) {
		return receita(ana, categoriaAna, agendamentoId, "PENDENTE", valor);
	}

	protected Long receitaCancelada(Long agendamentoId, String valor) {
		return receita(ana, categoriaAna, agendamentoId, "CANCELADO", valor);
	}

	protected Long receita(com.belagest.BelaGest.usuario.Usuario dona, Long categoriaId, Long agendamentoId,
			String status, String valor) {
		String sql = switch (status) {
			case "PAGO" -> """
					INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, agendamento_id,
					    descricao, valor, data_pagamento, forma_pagamento)
					VALUES (?, 'RECEITA', 'PAGO', ?, ?, 'Pagamento', ?, CURRENT_DATE, 'PIX') RETURNING id""";
			case "CANCELADO" -> """
					INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, agendamento_id,
					    descricao, valor, data_vencimento, data_cancelamento)
					VALUES (?, 'RECEITA', 'CANCELADO', ?, ?, 'Pagamento', ?, CURRENT_DATE, now()) RETURNING id""";
			default -> """
					INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, agendamento_id,
					    descricao, valor, data_vencimento)
					VALUES (?, 'RECEITA', 'PENDENTE', ?, ?, 'Pagamento', ?, CURRENT_DATE) RETURNING id""";
		};
		return jdbc.queryForObject(sql, Long.class, dona.getId(), categoriaId, agendamentoId, new BigDecimal(valor));
	}

	protected Long estorno(Long origemId, String valor) {
		return jdbc.queryForObject("""
				INSERT INTO lancamento_financeiro (usuario_id, tipo, status, origem_id, tipo_origem,
				    descricao, valor, data_pagamento, forma_pagamento)
				VALUES (?, 'ESTORNO', 'PAGO', ?, 'RECEITA', 'Estorno', ?, CURRENT_DATE, 'DINHEIRO') RETURNING id""",
				Long.class, ana.getId(), origemId, new BigDecimal(valor));
	}

	protected Long receitaCompensatoria(Long agendamentoId, Long estornoId, String valor) {
		return jdbc.queryForObject("""
				INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, agendamento_id,
				    corrige_id, tipo_corrigido, descricao, valor, data_pagamento, forma_pagamento)
				VALUES (?, 'RECEITA', 'PAGO', ?, ?, ?, 'ESTORNO', 'Correção', ?, CURRENT_DATE, 'PIX') RETURNING id""",
				Long.class, ana.getId(), categoriaAna, agendamentoId, estornoId, new BigDecimal(valor));
	}
}
