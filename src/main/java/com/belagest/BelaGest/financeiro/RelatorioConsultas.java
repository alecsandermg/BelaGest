package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

/**
 * Agregações dos relatórios, feitas inteiramente no banco e sempre restritas à usuária. Nenhuma
 * coleção de lançamentos é carregada em memória.
 */
@Component
class RelatorioConsultas {

    record Totais(BigDecimal receita, BigDecimal despesas, BigDecimal estornos, BigDecimal aReceber,
            BigDecimal aPagar, BigDecimal aReceberVencido, BigDecimal aPagarVencido) {
    }

    record LinhaCategoria(Long categoriaId, String nome, String tipo, BigDecimal total, BigDecimal estornos) {
    }

    private final EntityManager entityManager;

    RelatorioConsultas(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    Totais totais(Long usuarioId, LocalDate inicio, LocalDate fim, LocalDate hoje) {
        Object[] l = (Object[]) entityManager.createNativeQuery("""
                SELECT
                  coalesce(sum(valor) FILTER (WHERE tipo = 'RECEITA' AND status = 'PAGO'
                           AND data_pagamento BETWEEN :inicio AND :fim), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'DESPESA' AND status = 'PAGO'
                           AND data_pagamento BETWEEN :inicio AND :fim), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'ESTORNO' AND status = 'PAGO'
                           AND data_pagamento BETWEEN :inicio AND :fim), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'RECEITA' AND status = 'PENDENTE'), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'DESPESA' AND status = 'PENDENTE'), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'RECEITA' AND status = 'PENDENTE'
                           AND data_vencimento < :hoje), 0),
                  coalesce(sum(valor) FILTER (WHERE tipo = 'DESPESA' AND status = 'PENDENTE'
                           AND data_vencimento < :hoje), 0)
                FROM lancamento_financeiro
                WHERE usuario_id = :usuarioId""")
                .setParameter("usuarioId", usuarioId)
                .setParameter("inicio", inicio)
                .setParameter("fim", fim)
                .setParameter("hoje", hoje)
                .getSingleResult();
        return new Totais(valor(l[0]), valor(l[1]), valor(l[2]), valor(l[3]), valor(l[4]), valor(l[5]),
                valor(l[6]));
    }

    /**
     * Receitas e despesas pagas por categoria; estornos pagos atribuídos à categoria da receita de
     * origem (nunca há categoria de estorno).
     */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    List<LinhaCategoria> categorias(Long usuarioId, LocalDate inicio, LocalDate fim) {
        @SuppressWarnings("unchecked")
        List<Object[]> linhas = entityManager.createNativeQuery("""
                WITH mov AS (
                    SELECT l.categoria_id AS categoria_id, l.tipo AS tipo, l.valor AS total,
                           0::numeric AS estornos
                    FROM lancamento_financeiro l
                    WHERE l.usuario_id = :usuarioId AND l.status = 'PAGO' AND l.tipo IN ('RECEITA', 'DESPESA')
                      AND l.data_pagamento BETWEEN :inicio AND :fim
                    UNION ALL
                    SELECT o.categoria_id, 'RECEITA', 0::numeric, e.valor
                    FROM lancamento_financeiro e
                    JOIN lancamento_financeiro o ON o.id = e.origem_id AND o.usuario_id = e.usuario_id
                    WHERE e.usuario_id = :usuarioId AND e.tipo = 'ESTORNO' AND e.status = 'PAGO'
                      AND e.data_pagamento BETWEEN :inicio AND :fim
                )
                SELECT c.id, c.nome, m.tipo, sum(m.total), sum(m.estornos)
                FROM mov m
                JOIN categoria_financeira c ON c.id = m.categoria_id AND c.usuario_id = :usuarioId
                GROUP BY c.id, c.nome, m.tipo
                ORDER BY m.tipo DESC, lower(c.nome), c.id""")
                .setParameter("usuarioId", usuarioId)
                .setParameter("inicio", inicio)
                .setParameter("fim", fim)
                .getResultList();
        return linhas.stream().map(l -> new LinhaCategoria(((Number) l[0]).longValue(), (String) l[1],
                (String) l[2], valor(l[3]), valor(l[4]))).toList();
    }

    private static BigDecimal valor(Object o) {
        return o == null ? BigDecimal.ZERO : new BigDecimal(o.toString()).setScale(2, RoundingMode.HALF_UP);
    }
}
