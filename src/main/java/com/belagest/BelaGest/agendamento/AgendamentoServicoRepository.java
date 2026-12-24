package com.belagest.BelaGest.agendamento;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

public interface AgendamentoServicoRepository extends Repository<AgendamentoServico, Long> {

    <S extends AgendamentoServico> S save(S agendamentoServico);

    // Remoção explícita da associação ao retirar um serviço do agendamento (sem cascata)
    void delete(AgendamentoServico agendamentoServico);

    List<AgendamentoServico> findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(
            Long agendamentoId, Long usuarioId);

    List<AgendamentoServico> findByAgendamentoUsuarioIdAndAgendamentoIdInOrderByIdAsc(
            Long usuarioId, Collection<Long> agendamentoIds);

    Optional<AgendamentoServico> findByAgendamentoIdAndServicoIdAndAgendamentoUsuarioId(
            Long agendamentoId, Long servicoId, Long usuarioId);

    List<AgendamentoServico> findByServicoIdAndAgendamentoUsuarioIdAndAgendamentoStatusIn(
            Long servicoId, Long usuarioId, Collection<AgendamentoStatus> statuses);
}
