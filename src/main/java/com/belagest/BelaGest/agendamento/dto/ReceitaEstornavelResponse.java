package com.belagest.BelaGest.agendamento.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.integracao.FormaPagamentoEstorno;
import com.belagest.BelaGest.financeiro.integracao.ReceitaEstornavel;

/**
 * Receita paga do agendamento. Os campos "original" descrevem o pagamento recebido; o valor
 * restante estornável é o que ainda pode ser devolvido (original menos o já estornado).
 */
public record ReceitaEstornavelResponse(
        Long receitaId,
        String descricao,
        BigDecimal valorOriginal,
        LocalDate dataPagamentoOriginal,
        FormaPagamentoEstorno formaPagamentoOriginal,
        BigDecimal valorJaEstornado,
        BigDecimal valorRestanteEstornavel) {

    public static ReceitaEstornavelResponse de(ReceitaEstornavel r) {
        return new ReceitaEstornavelResponse(r.receitaId(), r.descricao(), r.valorOriginal(),
                r.dataPagamentoOriginal(), r.formaPagamentoOriginal(), r.valorJaEstornado(),
                r.valorRestanteEstornavel());
    }
}
