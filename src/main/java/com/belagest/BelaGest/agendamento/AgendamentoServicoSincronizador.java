package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoAlteracaoConflitanteException;
import com.belagest.BelaGest.servico.ServicoPrecoAbaixoDoRecebidoException;

import jakarta.persistence.EntityManager;

/**
 * Propaga mudanças de preço e duração de um serviço para os agendamentos AGENDADO e CONFIRMADO
 * que o utilizam. CONCLUIDO preserva o histórico e CANCELADO nunca é alterado.
 * Deve ser chamado na mesma transação (e sob o lock da agenda) da atualização do serviço:
 * se uma nova duração gerar sobreposição, ou se o novo preço deixar o total de algum agendamento
 * abaixo do valor líquido já recebido, a exceção desfaz a transação inteira.
 */
@Component
public class AgendamentoServicoSincronizador {

    private static final Set<AgendamentoStatus> STATUS_ATIVOS =
            Set.of(AgendamentoStatus.AGENDADO, AgendamentoStatus.CONFIRMADO);

    private final AgendamentoServicoRepository agendamentoServicoRepository;
    private final AgendamentoRepository agendamentoRepository;
    private final RecebimentosAgendamento recebimentos;
    private final EntityManager entityManager;

    public AgendamentoServicoSincronizador(
            AgendamentoServicoRepository agendamentoServicoRepository,
            AgendamentoRepository agendamentoRepository,
            RecebimentosAgendamento recebimentos,
            EntityManager entityManager) {
        this.agendamentoServicoRepository = agendamentoServicoRepository;
        this.agendamentoRepository = agendamentoRepository;
        this.recebimentos = recebimentos;
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void sincronizar(Long usuarioId, Servico servico, boolean duracaoAlterada) {
        List<AgendamentoServico> afetados = agendamentoServicoRepository
                .findByServicoIdAndAgendamentoUsuarioIdAndAgendamentoStatusIn(
                        servico.getId(), usuarioId, STATUS_ATIVOS);

        // Antes de alterar qualquer valor aplicado: nenhum agendamento pode ficar abaixo do recebido
        verificarTotaisContraRecebido(usuarioId, servico, afetados);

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

    /**
     * Calcula o total que cada agendamento afetado passaria a ter (itens deste serviço com o preço
     * novo, demais itens inalterados) e rejeita a operação inteira se algum ficar abaixo do valor
     * líquido já recebido. Roda sob o lock da usuária e antes de qualquer escrita nos itens.
     */
    private void verificarTotaisContraRecebido(Long usuarioId, Servico servico, List<AgendamentoServico> afetados) {
        if (afetados.isEmpty()) {
            return;
        }
        List<Long> agendamentoIds = afetados.stream()
                .map(item -> item.getAgendamento().getId()).distinct().toList();

        Map<Long, BigDecimal> totais = new HashMap<>();
        for (AgendamentoServico item : agendamentoServicoRepository
                .findByAgendamentoUsuarioIdAndAgendamentoIdInOrderByIdAsc(usuarioId, agendamentoIds)) {
            BigDecimal preco = item.getServico().getId().equals(servico.getId())
                    ? servico.getPreco()
                    : item.getPrecoAplicado();
            totais.merge(item.getAgendamento().getId(), preco, BigDecimal::add);
        }

        Set<Long> abaixo = new TreeSet<>();
        for (Long agendamentoId : agendamentoIds) {
            BigDecimal recebido = recebimentos.valorLiquidoRecebido(usuarioId, agendamentoId);
            if (totais.getOrDefault(agendamentoId, BigDecimal.ZERO).compareTo(recebido) < 0) {
                abaixo.add(agendamentoId);
            }
        }
        if (!abaixo.isEmpty()) {
            throw new ServicoPrecoAbaixoDoRecebidoException(List.copyOf(abaixo));
        }
    }
}
