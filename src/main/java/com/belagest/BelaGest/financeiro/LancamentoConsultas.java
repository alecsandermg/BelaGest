package com.belagest.BelaGest.financeiro;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

/**
 * Consultas nativas do módulo (listagem filtrada, nomes relacionados e histórico). Toda
 * consulta é restrita à usuária; os filtros entram sempre como parâmetros nomeados. O histórico
 * só tem inserção e leitura: não existe atualização nem exclusão.
 */
@Component
class LancamentoConsultas {

    record Detalhe(Long categoriaId, String categoriaNome, Long agendamentoId, Long clienteId,
            String clienteNome) {
    }

    record EventoHistorico(Long id, String tipoEvento, String statusAnterior, String statusNovo,
            String alteracoes, String motivo, String origem, Instant dataAlteracao) {
    }

    record Pagina(List<LancamentoFinanceiro> itens, long total) {
    }

    private final EntityManager entityManager;

    LancamentoConsultas(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    Pagina listar(Long usuarioId, LancamentoFiltro f, int pagina, int tamanho, String ordem) {
        StringBuilder filtros = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        params.put("usuarioId", usuarioId);
        if (f.tipo() != null) {
            filtros.append(" AND l.tipo = :tipo");
            params.put("tipo", f.tipo().name());
        }
        if (f.status() != null) {
            filtros.append(" AND l.status = :status");
            params.put("status", f.status().name());
        }
        if (f.categoriaId() != null) {
            filtros.append(" AND coalesce(l.categoria_id, o.categoria_id) = :categoriaId");
            params.put("categoriaId", f.categoriaId());
        }
        if (f.clienteId() != null) {
            filtros.append(" AND (coalesce(l.cliente_id, o.cliente_id) = :clienteId OR a.cliente_id = :clienteId)");
            params.put("clienteId", f.clienteId());
        }
        if (f.agendamentoId() != null) {
            filtros.append(" AND coalesce(l.agendamento_id, o.agendamento_id) = :agendamentoId");
            params.put("agendamentoId", f.agendamentoId());
        }
        if (f.vencimentoInicio() != null) {
            filtros.append(" AND l.data_vencimento >= :vencimentoInicio");
            params.put("vencimentoInicio", f.vencimentoInicio());
        }
        if (f.vencimentoFim() != null) {
            filtros.append(" AND l.data_vencimento <= :vencimentoFim");
            params.put("vencimentoFim", f.vencimentoFim());
        }
        if (f.pagamentoInicio() != null) {
            filtros.append(" AND l.data_pagamento >= :pagamentoInicio");
            params.put("pagamentoInicio", f.pagamentoInicio());
        }
        if (f.pagamentoFim() != null) {
            filtros.append(" AND l.data_pagamento <= :pagamentoFim");
            params.put("pagamentoFim", f.pagamentoFim());
        }

        String origem = """
                FROM lancamento_financeiro l
                LEFT JOIN lancamento_financeiro o ON o.id = l.origem_id AND o.usuario_id = l.usuario_id
                LEFT JOIN agendamento a ON a.id = coalesce(l.agendamento_id, o.agendamento_id)
                    AND a.usuario_id = l.usuario_id
                WHERE l.usuario_id = :usuarioId""" + filtros;

        Query contagem = entityManager.createNativeQuery("SELECT count(*) " + origem);
        params.forEach(contagem::setParameter);
        long total = ((Number) contagem.getSingleResult()).longValue();

        Query consulta = entityManager.createNativeQuery("SELECT l.* " + origem
                + " ORDER BY " + ordem, LancamentoFinanceiro.class);
        params.forEach(consulta::setParameter);
        consulta.setFirstResult(pagina * tamanho);
        consulta.setMaxResults(tamanho);
        @SuppressWarnings("unchecked")
        List<LancamentoFinanceiro> itens = consulta.getResultList();
        return new Pagina(itens, total);
    }

    /**
     * Categoria, agendamento e cliente de cada lançamento. Em estornos, tudo é derivado da receita de
     * origem; o cliente vem do agendamento ou, em receitas avulsas, do próprio cliente.
     */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    Map<Long, Detalhe> detalhes(Long usuarioId, List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Query consulta = entityManager.createNativeQuery("""
                SELECT l.id, cat.id, cat.nome, a.id, cli.id, cli.nome
                FROM lancamento_financeiro l
                LEFT JOIN lancamento_financeiro o ON o.id = l.origem_id AND o.usuario_id = l.usuario_id
                LEFT JOIN categoria_financeira cat ON cat.id = coalesce(l.categoria_id, o.categoria_id)
                    AND cat.usuario_id = l.usuario_id
                LEFT JOIN agendamento a ON a.id = coalesce(l.agendamento_id, o.agendamento_id)
                    AND a.usuario_id = l.usuario_id
                LEFT JOIN cliente cli ON cli.id = coalesce(a.cliente_id, l.cliente_id, o.cliente_id)
                    AND cli.usuario_id = l.usuario_id
                WHERE l.usuario_id = :usuarioId AND l.id IN (:ids)""");
        consulta.setParameter("usuarioId", usuarioId);
        consulta.setParameter("ids", ids);
        Map<Long, Detalhe> resultado = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> linhas = consulta.getResultList();
        for (Object[] linha : linhas) {
            resultado.put(((Number) linha[0]).longValue(), new Detalhe(
                    linha[1] == null ? null : ((Number) linha[1]).longValue(),
                    (String) linha[2],
                    linha[3] == null ? null : ((Number) linha[3]).longValue(),
                    linha[4] == null ? null : ((Number) linha[4]).longValue(),
                    (String) linha[5]));
        }
        return resultado;
    }

    // Sem @Transactional próprio: o INSERT exige a transação do chamador (executeUpdate falha sem ela)
    void registrarEvento(Long usuarioId, Long lancamentoId, String tipoEvento, StatusLancamento anterior,
            StatusLancamento novo, String alteracoesJson, String motivo, String origem, Instant quando) {
        Query insercao = entityManager.createNativeQuery("""
                INSERT INTO lancamento_status_historico
                    (usuario_id, lancamento_id, tipo_evento, status_anterior, status_novo, alteracoes,
                     motivo, origem, data_alteracao)
                VALUES (:usuarioId, :lancamentoId, :tipoEvento, :anterior, :novo, cast(:alteracoes as jsonb),
                     :motivo, :origem, :quando)""");
        insercao.setParameter("usuarioId", usuarioId);
        insercao.setParameter("lancamentoId", lancamentoId);
        insercao.setParameter("tipoEvento", tipoEvento);
        insercao.setParameter("anterior", anterior == null ? null : anterior.name());
        insercao.setParameter("novo", novo.name());
        insercao.setParameter("alteracoes", alteracoesJson);
        insercao.setParameter("motivo", motivo);
        insercao.setParameter("origem", origem);
        insercao.setParameter("quando", quando);
        insercao.executeUpdate();
    }

    /** Receitas do agendamento canceladas em bloco pelo cancelamento dele (origem registrada no histórico). */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    List<Long> receitasCanceladasPeloCancelamento(Long usuarioId, Long agendamentoId) {
        @SuppressWarnings("unchecked")
        List<Number> ids = entityManager.createNativeQuery("""
                SELECT l.id FROM lancamento_financeiro l
                WHERE l.usuario_id = :usuarioId AND l.agendamento_id = :agendamentoId
                  AND l.status = 'CANCELADO'
                  AND EXISTS (SELECT 1 FROM lancamento_status_historico h
                              WHERE h.lancamento_id = l.id AND h.usuario_id = l.usuario_id
                                AND h.tipo_evento = 'TRANSICAO_STATUS'
                                AND h.origem = 'CANCELAMENTO_AGENDAMENTO')
                ORDER BY l.id""")
                .setParameter("usuarioId", usuarioId)
                .setParameter("agendamentoId", agendamentoId)
                .getResultList();
        return ids.stream().map(Number::longValue).toList();
    }

    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    List<EventoHistorico> historico(Long usuarioId, Long lancamentoId) {
        Query consulta = entityManager.createNativeQuery("""
                SELECT id, tipo_evento, status_anterior, status_novo, cast(alteracoes as text), motivo, origem,
                       data_alteracao
                FROM lancamento_status_historico
                WHERE usuario_id = :usuarioId AND lancamento_id = :lancamentoId
                ORDER BY data_alteracao, id""");
        consulta.setParameter("usuarioId", usuarioId);
        consulta.setParameter("lancamentoId", lancamentoId);
        @SuppressWarnings("unchecked")
        List<Object[]> linhas = consulta.getResultList();
        return linhas.stream().map(l -> new EventoHistorico(
                ((Number) l[0]).longValue(), (String) l[1], (String) l[2], (String) l[3], (String) l[4],
                (String) l[5], (String) l[6], paraInstante(l[7]))).toList();
    }

    private static Instant paraInstante(Object valor) {
        return switch (valor) {
            case Instant instante -> instante;
            case OffsetDateTime odt -> odt.toInstant();
            case Timestamp ts -> ts.toInstant();
            default -> throw new IllegalStateException("Tipo de data inesperado: " + valor.getClass());
        };
    }
}
