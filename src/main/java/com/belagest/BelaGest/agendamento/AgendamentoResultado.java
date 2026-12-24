package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Visão completa de um agendamento, já materializada dentro da transação (sem proxies lazy).
 * {@code foraDoHorarioComercial} é só um aviso para a camada de API; nunca impede o agendamento.
 */
public record AgendamentoResultado(
        Long id,
        Long clienteId,
        String clienteNome,
        Instant dataHoraInicio,
        Instant dataHoraFim,
        AgendamentoStatus status,
        String observacoes,
        Instant dataCancelamento,
        BigDecimal precoTotal,
        long duracaoTotalMinutos,
        boolean foraDoHorarioComercial,
        List<ItemServico> servicos,
        LocalDateTime dataCriacao,
        LocalDateTime dataAtualizacao) {

    public record ItemServico(Long servicoId, String nome, BigDecimal precoAplicado, Integer duracaoAplicada) {
    }
}
