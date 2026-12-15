package com.belagest.BelaGest.agendamento.dto;

import java.time.OffsetDateTime;
import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Corpo de criação e de edição (PUT substitui todos os campos editáveis). A proprietária
 * nunca vem do corpo: ela é sempre a usuária autenticada.
 */
public record AgendamentoRequest(
        @NotNull(message = "A cliente é obrigatória")
        Long clienteId,

        @NotNull(message = "A data e a hora de início são obrigatórias")
        OffsetDateTime dataHoraInicio,

        @NotEmpty(message = "Informe ao menos um serviço")
        List<@NotNull(message = "Informe apenas serviços válidos") Long> servicoIds,

        String observacoes) {
}
