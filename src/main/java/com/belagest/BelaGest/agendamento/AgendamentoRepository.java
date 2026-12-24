package com.belagest.BelaGest.agendamento;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface AgendamentoRepository extends Repository<Agendamento, Long> {

    <S extends Agendamento> S save(S agendamento);

    <S extends Agendamento> S saveAndFlush(S agendamento);

    Optional<Agendamento> findByIdAndUsuarioId(Long id, Long usuarioId);

    /** Relê a linha do agendamento travada (SELECT ... FOR UPDATE); só vale dentro de uma transação. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Agendamento a where a.id = :id and a.usuario.id = :usuarioId")
    Optional<Agendamento> findComBloqueioByIdAndUsuarioId(@Param("id") Long id,
            @Param("usuarioId") Long usuarioId);

    // O intervalo é semiaberto: inicio inclusivo, fim exclusivo.
    List<Agendamento> findByUsuarioIdAndDataHoraInicioGreaterThanEqualAndDataHoraInicioLessThanOrderByDataHoraInicioAscIdAsc(
            Long usuarioId, Instant inicio, Instant fim);

    List<Agendamento> findByUsuarioIdAndClienteIdOrderByDataHoraInicioAscIdAsc(Long usuarioId, Long clienteId);

    @Query("""
            select a from Agendamento a
            where a.usuario.id = :usuarioId and a.dataHoraInicio >= :inicio and a.dataHoraInicio < :fim
              and a.status in (com.belagest.BelaGest.agendamento.AgendamentoStatus.AGENDADO,
                               com.belagest.BelaGest.agendamento.AgendamentoStatus.CONFIRMADO)
            order by a.dataHoraInicio, a.id
            """)
    List<Agendamento> findBloqueantesByUsuarioIdEIntervalo(@Param("usuarioId") Long usuarioId,
            @Param("inicio") Instant inicio, @Param("fim") Instant fim);

    /**
     * Ids dos agendamentos AGENDADO/CONFIRMADO da usuária que se sobrepõem a [inicio, fim),
     * ignorando {@code excluirId}. O fim de cada um é o início somado às durações aplicadas.
     * Intervalos que apenas se tocam não se sobrepõem.
     */
    @Query(nativeQuery = true, value = """
            select a.id from agendamento a
            where a.usuario_id = :usuarioId
              and a.status in ('AGENDADO', 'CONFIRMADO')
              and a.id <> :excluirId
              and a.data_hora_inicio < cast(:fim as timestamp with time zone)
              and a.data_hora_inicio + (coalesce((select sum(s.duracao_aplicada)
                                                  from agendamento_servico s
                                                  where s.agendamento_id = a.id), 0)
                                        * interval '1 minute')
                  > cast(:inicio as timestamp with time zone)
            order by a.data_hora_inicio, a.id
            """)
    List<Long> findIdsConflitantes(@Param("usuarioId") Long usuarioId, @Param("inicio") Instant inicio,
            @Param("fim") Instant fim, @Param("excluirId") Long excluirId);
}
