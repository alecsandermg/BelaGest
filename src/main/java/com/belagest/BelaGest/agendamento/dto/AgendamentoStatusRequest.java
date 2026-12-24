package com.belagest.BelaGest.agendamento.dto;

import com.belagest.BelaGest.agendamento.AgendamentoStatus;

import jakarta.validation.constraints.NotNull;

/** Novo status desejado; {@code motivo} é opcional e só vale para o cancelamento. */
public record AgendamentoStatusRequest(
        @NotNull(message = "O status é obrigatório")
        AgendamentoStatus status,

        String motivo) {
}
