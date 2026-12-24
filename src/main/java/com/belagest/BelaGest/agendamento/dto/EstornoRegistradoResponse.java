package com.belagest.BelaGest.agendamento.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.integracao.EstornoRegistrado;
import com.belagest.BelaGest.financeiro.integracao.FormaPagamentoEstorno;

/** Estorno gravado: {@code estornoId} é o lançamento de estorno; {@code receitaId}, a receita estornada. */
public record EstornoRegistradoResponse(
        Long estornoId,
        Long receitaId,
        BigDecimal valorEstorno,
        LocalDate dataPagamentoEstorno,
        FormaPagamentoEstorno formaPagamentoEstorno) {

    public static EstornoRegistradoResponse de(EstornoRegistrado e) {
        return new EstornoRegistradoResponse(e.estornoId(), e.receitaId(), e.valorEstorno(),
                e.dataPagamentoEstorno(), e.formaPagamentoEstorno());
    }
}
