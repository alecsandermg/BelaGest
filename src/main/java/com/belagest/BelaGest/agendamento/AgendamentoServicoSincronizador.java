package com.belagest.BelaGest.agendamento;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoAlteracaoConflitanteException;

import jakarta.persistence.EntityManager;

/**
 * Propaga mudanças de preço e duração de um serviço para os agendamentos AGENDADO e CONFIRMADO
 * que o utilizam. CONCLUIDO preserva o histórico e CANCELADO nunca é alterado.
 * Deve ser chamado na mesma transação (e sob o lock da agenda) da atualização do serviço:
 * se uma nova duração gerar sobreposição, a exceção desfaz a transação inteira.
 */
@Component
public class AgendamentoServicoSincronizador {

    private static final Set<AgendamentoStatus> STATUS_ATIVOS =
            Set.of(AgendamentoStatus.AGENDADO, AgendamentoStatus.CONFIRMADO);

    private final AgendamentoServicoRepository agendamentoServicoRepository;
    private final AgendamentoRepository agendamentoRepository;
    private final EntityManager entityManager;

    public AgendamentoServicoSincronizador(
            AgendamentoServicoRepository agendamentoServicoRepository,
            AgendamentoRepository agendamentoRepository,
            EntityManager entityManager) {
        this.agendamentoServicoRepository = agendamentoServicoRepository;
        this.agendamentoRepository = agendamentoRepository;
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void sincronizar(Long usuarioId, Servico servico, boolean duracaoAlterada) {
        List<AgendamentoServico> afetados = agendamentoServicoRepository
                .findByServicoIdAndAgendamentoUsuarioIdAndAgendamentoStatusIn(
                        servico.getId(), usuarioId, STATUS_ATIVOS);

        for (AgendamentoServico item : afetados) {
            item.setPrecoAplicado(servico.getPreco());
            item.setDuracaoAplicada(servico.getDuracaoMinutos());
        }

        if (!duracaoAlterada || afetados.isEmpty()) {
            return;
        }

        // As novas durações precisam estar no banco para a checagem de sobreposição enxergá-las
        entityManager.flush();

        Set<Long> conflitantes = new TreeSet<>();
        for (AgendamentoServico item : afetados) {
            Agendamento agendamento = item.getAgendamento();
            if (conflitantes.contains(agendamento.getId())) {
                continue;
            }
            long minutos = agendamentoServicoRepository
                    .findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(agendamento.getId(), usuarioId)
                    .stream().mapToLong(AgendamentoServico::getDuracaoAplicada).sum();
            Instant inicio = agendamento.getDataHoraInicio();
            Instant fim = inicio.plus(minutos, ChronoUnit.MINUTES);
            if (!agendamentoRepository.findIdsConflitantes(usuarioId, inicio, fim, agendamento.getId())
                    .isEmpty()) {
                conflitantes.add(agendamento.getId());
            }
        }

        if (!conflitantes.isEmpty()) {
            throw new ServicoAlteracaoConflitanteException(List.copyOf(conflitantes));
        }
    }
}
