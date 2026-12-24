package com.belagest.BelaGest.agendamento.dto;

import java.util.List;

import com.belagest.BelaGest.agendamento.AgendamentoCancelamentoResultado;

/** Agendamento cancelado, estornos registrados e receitas pendentes baixadas na mesma operação. */
public record AgendamentoCancelamentoResponse(
        AgendamentoResponse agendamento,
        List<EstornoRegistradoResponse> estornos,
        List<Long> receitasPendentesCanceladas) {

    public static AgendamentoCancelamentoResponse de(AgendamentoCancelamentoResultado r) {
        return new AgendamentoCancelamentoResponse(
                AgendamentoResponse.de(r.agendamento()),
                r.estornos().stream().map(EstornoRegistradoResponse::de).toList(),
                r.receitasPendentesCanceladas());
    }
}
