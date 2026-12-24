package com.belagest.BelaGest.financeiro.integracao;

import java.util.List;
import java.util.UUID;

/**
 * Contrato do módulo financeiro consumido pelo cancelamento de agendamentos. Os métodos que
 * escrevem exigem a transação do chamador e o lock da usuária ({@code AgendaBloqueio}) já
 * adquirido; tudo o que eles gravam é confirmado ou desfeito junto com o cancelamento.
 */
public interface CancelamentoFinanceiro {

    /** Receitas pagas do agendamento, com valores estornados e estornáveis. Vazio se não houver. */
    List<ReceitaEstornavel> receitasEstornaveis(Long usuarioId, Long agendamentoId);

    /**
     * Registra os estornos, na ordem, contra receitas pagas do agendamento. Cada estorno usa uma
     * chave de idempotência derivada de {@code chave} e da posição; uma lista não vazia exige
     * {@code chave}.
     */
    List<EstornoRegistrado> registrarEstornos(Long usuarioId, Long agendamentoId,
            List<EstornoSolicitado> estornos, UUID chave);

    /** Estornos já gravados por uma execução anterior da mesma chave e quantidade de estornos. */
    List<EstornoRegistrado> estornosDaOperacao(Long usuarioId, UUID chave, int quantidade);

    /** Cancela as receitas pendentes do agendamento, com histórico. Devolve os ids cancelados. */
    List<Long> cancelarReceitasPendentes(Long usuarioId, Long agendamentoId);

    /** Ids das receitas do agendamento canceladas pelo cancelamento dele (consulta). */
    List<Long> receitasPendentesCanceladas(Long usuarioId, Long agendamentoId);

}
