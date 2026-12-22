package com.belagest.BelaGest.financeiro.integracao;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Estorno gravado: {@code estornoId} é o lançamento ESTORNO; {@code receitaId} é a receita de origem. */
public record EstornoRegistrado(
        Long estornoId,
        Long receitaId,
        BigDecimal valorEstorno,
        LocalDate dataPagamentoEstorno,
        FormaPagamentoEstorno formaPagamentoEstorno) {
}
