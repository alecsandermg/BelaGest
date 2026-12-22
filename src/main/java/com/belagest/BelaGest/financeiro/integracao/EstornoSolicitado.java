package com.belagest.BelaGest.financeiro.integracao;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Estorno pedido dentro do cancelamento: valor, data e forma são os da devolução efetiva. */
public record EstornoSolicitado(
        Long receitaId,
        BigDecimal valorEstorno,
        LocalDate dataPagamentoEstorno,
        FormaPagamentoEstorno formaPagamentoEstorno) {
}
