package com.belagest.BelaGest.agendamento;

import java.util.List;

import com.belagest.BelaGest.financeiro.integracao.EstornoRegistrado;

/** Resultado do cancelamento; {@code repetida} indica que a chave já havia sido processada. */
public record AgendamentoCancelamentoResultado(
        AgendamentoResultado agendamento,
        List<EstornoRegistrado> estornos,
        List<Long> receitasPendentesCanceladas,
        boolean repetida) {
}
