package com.belagest.BelaGest.agendamento;

import java.time.Instant;
import java.util.List;

/**
 * Dados editáveis de um agendamento. A proprietária nunca faz parte do comando:
 * ela vem sempre da usuária autenticada.
 */
public record AgendamentoComando(
        Long clienteId,
        Instant dataHoraInicio,
        List<Long> servicoIds,
        String observacoes) {
}
