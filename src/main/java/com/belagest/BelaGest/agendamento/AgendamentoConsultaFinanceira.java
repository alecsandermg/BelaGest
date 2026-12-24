package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.financeiro.integracao.ConsultaAgendamento;
import com.belagest.BelaGest.financeiro.integracao.ResumoAgendamento;
import com.belagest.BelaGest.financeiro.integracao.SituacaoAgendamento;

/**
 * Implementa o contrato do financeiro para consultar agendamentos. Toda busca é restrita à
 * usuária informada, e o total é a soma dos preços aplicados (os mesmos que formam
 * {@code precoTotal} na API).
 */
@Component
class AgendamentoConsultaFinanceira implements ConsultaAgendamento {

    private final AgendamentoRepository agendamentoRepository;
    private final AgendamentoServicoRepository agendamentoServicoRepository;

    AgendamentoConsultaFinanceira(
            AgendamentoRepository agendamentoRepository,
            AgendamentoServicoRepository agendamentoServicoRepository) {
        this.agendamentoRepository = agendamentoRepository;
        this.agendamentoServicoRepository = agendamentoServicoRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ResumoAgendamento> resumir(Long usuarioId, Long agendamentoId) {
        return agendamentoRepository.findByIdAndUsuarioId(agendamentoId, usuarioId).map(agendamento -> {
            BigDecimal total = agendamentoServicoRepository
                    .findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(agendamento.getId(), usuarioId)
                    .stream()
                    .map(AgendamentoServico::getPrecoAplicado)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return new ResumoAgendamento(agendamento.getId(), total,
                    SituacaoAgendamento.valueOf(agendamento.getStatus().name()));
        });
    }

}
