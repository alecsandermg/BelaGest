package com.belagest.BelaGest.agendamento.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

import com.belagest.BelaGest.agendamento.AgendamentoResultado;
import com.belagest.BelaGest.agendamento.AgendamentoStatus;
import com.belagest.BelaGest.agendamento.HorarioComercial;

/**
 * Datas e horas em ISO-8601 com offset, sempre no fuso de negócio (America/Sao_Paulo).
 * {@code foraDoHorarioComercial} é apenas um aviso: nunca impede o agendamento.
 */
public record AgendamentoResponse(
        Long id,
        Long clienteId,
        String clienteNome,
        OffsetDateTime dataHoraInicio,
        OffsetDateTime dataHoraFim,
        AgendamentoStatus status,
        String observacoes,
        OffsetDateTime dataCancelamento,
        BigDecimal precoTotal,
        long duracaoTotalMinutos,
        boolean foraDoHorarioComercial,
        List<AgendamentoServicoResponse> servicos,
        OffsetDateTime dataCriacao,
        OffsetDateTime dataAtualizacao) {

    public static AgendamentoResponse de(AgendamentoResultado resultado) {
        return new AgendamentoResponse(
                resultado.id(),
                resultado.clienteId(),
                resultado.clienteNome(),
                noFusoDeNegocio(resultado.dataHoraInicio()),
                noFusoDeNegocio(resultado.dataHoraFim()),
                resultado.status(),
                resultado.observacoes(),
                resultado.dataCancelamento() == null ? null : noFusoDeNegocio(resultado.dataCancelamento()),
                resultado.precoTotal(),
                resultado.duracaoTotalMinutos(),
                resultado.foraDoHorarioComercial(),
                resultado.servicos().stream()
                        .map(item -> new AgendamentoServicoResponse(
                                item.servicoId(), item.nome(), item.precoAplicado(), item.duracaoAplicada()))
                        .toList(),
                noFusoDeNegocio(resultado.dataCriacao()),
                noFusoDeNegocio(resultado.dataAtualizacao()));
    }

    private static OffsetDateTime noFusoDeNegocio(Instant instante) {
        return instante.atZone(HorarioComercial.FUSO).toOffsetDateTime();
    }

    // As datas de criação/atualização da entidade já são horário local de America/Sao_Paulo
    private static OffsetDateTime noFusoDeNegocio(LocalDateTime local) {
        return local.atZone(HorarioComercial.FUSO).toOffsetDateTime();
    }
}
