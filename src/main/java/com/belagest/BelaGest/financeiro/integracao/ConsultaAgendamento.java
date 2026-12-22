package com.belagest.BelaGest.financeiro.integracao;

import java.util.Optional;

/**
 * Contrato definido pelo módulo financeiro e implementado pelo módulo de agendamentos: dá ao
 * financeiro a visão de um agendamento de que ele precisa (total e situação), sem que o
 * financeiro conheça entidades, repositórios ou enums de agendamento.
 *
 * <p>A consulta é sempre restrita à usuária informada: agendamento de outra usuária equivale a
 * inexistente.
 */
public interface ConsultaAgendamento {

    Optional<ResumoAgendamento> resumir(Long usuarioId, Long agendamentoId);

}
