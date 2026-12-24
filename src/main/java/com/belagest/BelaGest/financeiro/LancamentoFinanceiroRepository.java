package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/**
 * Sem exclusão: lançamentos nunca são removidos. As mudanças de estado são UPDATEs condicionais
 * ao status PENDENTE e devolvem o número de linhas afetadas; zero significa que o estado mudou
 * concorrentemente e a operação deve ser recusada.
 */
public interface LancamentoFinanceiroRepository extends Repository<LancamentoFinanceiro, Long> {

    <S extends LancamentoFinanceiro> S saveAndFlush(S lancamento);

    Optional<LancamentoFinanceiro> findByIdAndUsuarioId(Long id, Long usuarioId);

    Optional<LancamentoFinanceiro> findByUsuarioIdAndChaveIdempotencia(Long usuarioId, UUID chaveIdempotencia);

    /** Trava a linha do lançamento (SELECT ... FOR UPDATE); só vale dentro de uma transação. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LancamentoFinanceiro l where l.id = :id and l.usuarioId = :usuarioId")
    Optional<LancamentoFinanceiro> findComBloqueioByIdAndUsuarioId(@Param("id") Long id,
            @Param("usuarioId") Long usuarioId);

    boolean existsByCorrigeIdAndUsuarioId(Long corrigeId, Long usuarioId);

    List<LancamentoFinanceiro> findByUsuarioIdAndAgendamentoIdAndTipoAndStatusOrderByIdAsc(Long usuarioId,
            Long agendamentoId, TipoLancamento tipo, StatusLancamento status);

    /** Receitas pendentes do agendamento, travadas para a baixa atômica do cancelamento. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from LancamentoFinanceiro l
            where l.usuarioId = :usuarioId and l.agendamentoId = :agendamentoId and l.status = :pendente
            order by l.id
            """)
    List<LancamentoFinanceiro> findPendentesComBloqueio(@Param("usuarioId") Long usuarioId,
            @Param("agendamentoId") Long agendamentoId, @Param("pendente") StatusLancamento pendente);

    /** Soma dos estornos pagos de uma receita. */
    @Query("""
            select coalesce(sum(e.valor), 0) from LancamentoFinanceiro e
            where e.usuarioId = :usuarioId and e.origemId = :origemId
              and e.tipo = :estorno and e.status = :pago
            """)
    BigDecimal somarEstornos(@Param("usuarioId") Long usuarioId, @Param("origemId") Long origemId,
            @Param("estorno") TipoLancamento estorno, @Param("pago") StatusLancamento pago);

    /** Soma dos estornos pagos por receita de origem: linhas {origemId, soma}. */
    @Query("""
            select e.origemId, sum(e.valor) from LancamentoFinanceiro e
            where e.usuarioId = :usuarioId and e.origemId in :origemIds
              and e.tipo = :estorno and e.status = :pago
            group by e.origemId
            """)
    List<Object[]> somarEstornosPorOrigem(@Param("usuarioId") Long usuarioId,
            @Param("origemIds") List<Long> origemIds, @Param("estorno") TipoLancamento estorno,
            @Param("pago") StatusLancamento pago);

    /**
     * Baixa em lote das receitas pendentes do agendamento (cancelamento do agendamento). Não limpa o
     * contexto de persistência: o chamador continua usando entidades já carregadas.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            update LancamentoFinanceiro l
            set l.status = :cancelado, l.motivoCancelamento = :motivo, l.dataCancelamento = :agora,
                l.dataAtualizacao = :agora
            where l.usuarioId = :usuarioId and l.agendamentoId = :agendamentoId and l.status = :pendente
            """)
    int cancelarPendentesDoAgendamento(@Param("usuarioId") Long usuarioId,
            @Param("agendamentoId") Long agendamentoId, @Param("cancelado") StatusLancamento cancelado,
            @Param("pendente") StatusLancamento pendente, @Param("motivo") String motivo,
            @Param("agora") Instant agora);

    @Query(nativeQuery = true, value = "select count(*) from cliente where id = :clienteId and usuario_id = :usuarioId")
    long contarClienteDaUsuaria(@Param("clienteId") Long clienteId, @Param("usuarioId") Long usuarioId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LancamentoFinanceiro l
            set l.status = :pago, l.dataPagamento = :dataPagamento, l.formaPagamento = :forma,
                l.chaveIdempotencia = :chave, l.dataAtualizacao = :agora
            where l.id = :id and l.usuarioId = :usuarioId and l.status = :pendente
            """)
    int pagar(@Param("id") Long id, @Param("usuarioId") Long usuarioId,
            @Param("pago") StatusLancamento pago, @Param("pendente") StatusLancamento pendente,
            @Param("dataPagamento") LocalDate dataPagamento, @Param("forma") FormaPagamento forma,
            @Param("chave") UUID chave, @Param("agora") Instant agora);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LancamentoFinanceiro l
            set l.status = :cancelado, l.motivoCancelamento = :motivo, l.dataCancelamento = :agora,
                l.dataAtualizacao = :agora
            where l.id = :id and l.usuarioId = :usuarioId and l.status = :pendente
            """)
    int cancelar(@Param("id") Long id, @Param("usuarioId") Long usuarioId,
            @Param("cancelado") StatusLancamento cancelado, @Param("pendente") StatusLancamento pendente,
            @Param("motivo") String motivo, @Param("agora") Instant agora);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update LancamentoFinanceiro l
            set l.descricao = :descricao, l.valor = :valor, l.dataVencimento = :dataVencimento,
                l.categoriaId = :categoriaId, l.observacoes = :observacoes, l.clienteId = :clienteId,
                l.dataAtualizacao = :agora
            where l.id = :id and l.usuarioId = :usuarioId and l.status = :pendente
            """)
    int editar(@Param("id") Long id, @Param("usuarioId") Long usuarioId,
            @Param("pendente") StatusLancamento pendente, @Param("descricao") String descricao,
            @Param("valor") BigDecimal valor, @Param("dataVencimento") LocalDate dataVencimento,
            @Param("categoriaId") Long categoriaId, @Param("observacoes") String observacoes,
            @Param("clienteId") Long clienteId, @Param("agora") Instant agora);
}
