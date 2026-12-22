package com.belagest.BelaGest.financeiro.integracao;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Receita paga de um agendamento com o quanto dela já foi estornado e o quanto ainda pode ser.
 * Os dados de pagamento são os da receita original, não dos estornos.
 */
public record ReceitaEstornavel(
        Long receitaId,
        String descricao,
        BigDecimal valorOriginal,
        LocalDate dataPagamentoOriginal,
        FormaPagamentoEstorno formaPagamentoOriginal,
        BigDecimal valorJaEstornado,
        BigDecimal valorRestanteEstornavel) {
}
