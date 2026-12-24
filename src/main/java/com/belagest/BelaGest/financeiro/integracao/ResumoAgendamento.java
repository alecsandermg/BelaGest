package com.belagest.BelaGest.financeiro.integracao;

import java.math.BigDecimal;

/**
 * Visão financeira de um agendamento. {@code total} é a soma dos preços aplicados aos
 * serviços do agendamento.
 */
public record ResumoAgendamento(Long id, BigDecimal total, SituacaoAgendamento situacao) {

    public ResumoAgendamento {
        total = total == null ? BigDecimal.ZERO : total;
    }

}
