package com.belagest.BelaGest.agendamento.dto;

import java.math.BigDecimal;

public record AgendamentoServicoResponse(
        Long servicoId,
        String nome,
        BigDecimal precoAplicado,
        Integer duracaoAplicada) {
}
