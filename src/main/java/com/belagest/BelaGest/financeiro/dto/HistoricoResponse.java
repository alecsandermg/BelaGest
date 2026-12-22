package com.belagest.BelaGest.financeiro.dto;

import java.time.OffsetDateTime;

import tools.jackson.databind.JsonNode;

/** Evento do histórico. {@code alteracoes} só existe em edições: campo → {de, para}. */
public record HistoricoResponse(
        Long id,
        String tipoEvento,
        String statusAnterior,
        String statusNovo,
        JsonNode alteracoes,
        String motivo,
        String origem,
        OffsetDateTime dataAlteracao) {
}
