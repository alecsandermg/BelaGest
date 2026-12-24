package com.belagest.BelaGest.agendamento;

import java.util.List;

import org.springframework.data.repository.Repository;

public interface AgendamentoStatusHistoricoRepository extends Repository<AgendamentoStatusHistorico, Long> {

    <S extends AgendamentoStatusHistorico> S save(S historico);

    List<AgendamentoStatusHistorico> findByAgendamentoIdAndAgendamentoUsuarioIdOrderByDataAlteracaoAscIdAsc(
            Long agendamentoId, Long usuarioId);
}
