package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;

import jakarta.persistence.EntityManager;

/**
 * Cálculo no banco (uma única consulta agregada, sempre filtrada pela usuária):
 * receitas PAGAS do agendamento menos os ESTORNOS pagos cuja origem é uma dessas receitas.
 * Receitas compensatórias pagas do agendamento contam como receita.
 */
@Component
class RecebimentosAgendamentoJpa implements RecebimentosAgendamento {

    private static final String LIQUIDO = """
            SELECT coalesce((SELECT sum(r.valor) FROM lancamento_financeiro r
                             WHERE r.usuario_id = :usuarioId AND r.agendamento_id = :agendamentoId
                               AND r.tipo = 'RECEITA' AND r.status = 'PAGO'), 0)
                 - coalesce((SELECT sum(e.valor) FROM lancamento_financeiro e
                             JOIN lancamento_financeiro o ON o.id = e.origem_id AND o.usuario_id = e.usuario_id
                             WHERE e.usuario_id = :usuarioId AND e.tipo = 'ESTORNO' AND e.status = 'PAGO'
                               AND o.agendamento_id = :agendamentoId
                               AND o.tipo = 'RECEITA' AND o.status = 'PAGO'), 0)
            """;

    private final EntityManager entityManager;

    RecebimentosAgendamentoJpa(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    // Lê dentro da transação do chamador, que já detém o lock da usuária
    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public BigDecimal valorLiquidoRecebido(Long usuarioId, Long agendamentoId) {
        Object resultado = entityManager.createNativeQuery(LIQUIDO)
                .setParameter("usuarioId", usuarioId)
                .setParameter("agendamentoId", agendamentoId)
                .getSingleResult();
        return resultado == null ? BigDecimal.ZERO : new BigDecimal(resultado.toString());
    }

}
