package com.belagest.BelaGest.financeiro;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

/**
 * Grava uma única ocorrência mensal em transação própria: uma falha ou um conflito numa
 * competência nunca desfaz as demais. A unicidade (despesa_recorrente_id, competencia) é do banco:
 * o INSERT ... ON CONFLICT DO NOTHING não gera erro nem marca a transação para rollback quando
 * outra execução gravou antes.
 */
@Component
public class OcorrenciaRecorrenteGravador {

    private static final String ORIGEM = "GERACAO_RECORRENCIA";

    private final DespesaRecorrenteRepository recorrenteRepository;
    private final CategoriaFinanceiraRepository categoriaRepository;
    private final LancamentoConsultas consultas;
    private final EntityManager entityManager;
    private final Clock clock;

    OcorrenciaRecorrenteGravador(DespesaRecorrenteRepository recorrenteRepository,
            CategoriaFinanceiraRepository categoriaRepository, LancamentoConsultas consultas,
            EntityManager entityManager, Clock clock) {
        this.recorrenteRepository = recorrenteRepository;
        this.categoriaRepository = categoriaRepository;
        this.consultas = consultas;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** Devolve true se gravou; false se a ocorrência não se aplica (mais) ou já existia. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean gravar(Long recorrenteId, LocalDate competencia, LocalDate hoje) {
        // Relê sob o lock da linha: a recorrência pode ter sido alterada ou desativada desde a seleção
        DespesaRecorrente r = recorrenteRepository.findComBloqueioById(recorrenteId).orElse(null);
        if (r == null || !r.isAtiva()
                || competencia.isBefore(r.getCompetenciaInicio())
                || (r.getCompetenciaFim() != null && competencia.isAfter(r.getCompetenciaFim()))
                || r.geracaoDe(competencia).isAfter(hoje)) {
            return false;
        }
        boolean categoriaValida = categoriaRepository.findByIdAndUsuarioId(r.getCategoriaId(), r.getUsuarioId())
                .map(CategoriaFinanceira::isAtiva).orElse(false);
        if (!categoriaValida) {
            return false;
        }

        @SuppressWarnings("unchecked")
        java.util.List<Number> ids = entityManager.createNativeQuery("""
                INSERT INTO lancamento_financeiro
                    (usuario_id, tipo, status, categoria_id, despesa_recorrente_id, competencia,
                     descricao, valor, data_vencimento)
                VALUES (:usuarioId, 'DESPESA', 'PENDENTE', :categoriaId, :recorrenteId, :competencia,
                        :descricao, :valor, :vencimento)
                ON CONFLICT (despesa_recorrente_id, competencia) WHERE despesa_recorrente_id IS NOT NULL
                DO NOTHING
                RETURNING id""")
                .setParameter("usuarioId", r.getUsuarioId())
                .setParameter("categoriaId", r.getCategoriaId())
                .setParameter("recorrenteId", r.getId())
                .setParameter("competencia", competencia)
                .setParameter("descricao", r.getDescricao())
                .setParameter("valor", r.getValor())
                .setParameter("vencimento", r.vencimentoDe(competencia))
                .getResultList();
        if (ids.isEmpty()) {
            return false;
        }
        consultas.registrarEvento(r.getUsuarioId(), ids.get(0).longValue(), "CRIACAO", null,
                StatusLancamento.PENDENTE, null, null, ORIGEM, clock.instant().truncatedTo(ChronoUnit.MICROS));
        return true;
    }
}
