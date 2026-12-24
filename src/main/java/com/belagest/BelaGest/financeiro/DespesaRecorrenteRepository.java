package com.belagest.BelaGest.financeiro;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Sem exclusão: despesas recorrentes só são desativadas. */
public interface DespesaRecorrenteRepository extends Repository<DespesaRecorrente, Long> {

    <S extends DespesaRecorrente> S saveAndFlush(S recorrente);

    Optional<DespesaRecorrente> findByIdAndUsuarioId(Long id, Long usuarioId);

    /** Trava a linha (SELECT ... FOR UPDATE); só vale dentro de uma transação. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from DespesaRecorrente r where r.id = :id and r.usuarioId = :usuarioId")
    Optional<DespesaRecorrente> findComBloqueioByIdAndUsuarioId(@Param("id") Long id,
            @Param("usuarioId") Long usuarioId);

    /** Trava a linha pelo id, para o job (que roda sem usuária autenticada). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from DespesaRecorrente r where r.id = :id")
    Optional<DespesaRecorrente> findComBloqueioById(@Param("id") Long id);

    List<DespesaRecorrente> findByUsuarioIdOrderByIdAsc(Long usuarioId);

    List<DespesaRecorrente> findByUsuarioIdAndAtivaOrderByIdAsc(Long usuarioId, boolean ativa);

    List<DespesaRecorrente> findByAtivaTrueOrderByIdAsc();

    /**
     * Próximas ocorrências devidas em {@code hoje} e ainda não geradas, das recorrências ativas com
     * categoria ativa, da competência mais antiga para a mais nova (desempate pelo id da recorrência).
     * Paginação por cursor (competência, id) exclusivo: devolve no máximo {@code limite} linhas
     * {id da recorrência, competência}, sem carregar o backlog. A série de competências de cada
     * recorrência vai até hoje + antecedência (o vencimento cai no dia 1 ou depois).
     */
    @Query(value = """
            SELECT r.id AS recorrente_id, CAST(g.d AS date) AS competencia
            FROM despesa_recorrente r
            CROSS JOIN LATERAL generate_series(
                    CAST(r.competencia_inicio AS timestamp),
                    CAST(LEAST(r.competencia_fim, CAST(:hoje AS date) + r.antecedencia_dias) AS timestamp),
                    INTERVAL '1 month') AS g(d)
            WHERE r.ativa
              AND CAST(g.d AS date) + (r.dia_vencimento - 1) - r.antecedencia_dias <= CAST(:hoje AS date)
              AND (CAST(g.d AS date) > CAST(:cursorCompetencia AS date)
                   OR (CAST(g.d AS date) = CAST(:cursorCompetencia AS date) AND r.id > :cursorId))
              AND EXISTS (SELECT 1 FROM categoria_financeira c
                          WHERE c.id = r.categoria_id AND c.usuario_id = r.usuario_id AND c.ativa)
              AND NOT EXISTS (SELECT 1 FROM lancamento_financeiro l
                              WHERE l.despesa_recorrente_id = r.id AND l.competencia = CAST(g.d AS date))
            ORDER BY CAST(g.d AS date), r.id
            LIMIT :limite
            """, nativeQuery = true)
    List<Object[]> proximasOcorrenciasDevidas(@Param("hoje") LocalDate hoje,
            @Param("cursorCompetencia") LocalDate cursorCompetencia, @Param("cursorId") long cursorId,
            @Param("limite") int limite);

    /** Competências já geradas (qualquer status, inclusive canceladas) de uma recorrência. */
    @Query("select l.competencia from LancamentoFinanceiro l where l.despesaRecorrenteId = :id")
    List<LocalDate> competenciasGeradas(@Param("id") Long id);

    /** Linha única {menor, maior} competência gerada; nulos quando nada foi gerado. */
    @Query("""
            select min(l.competencia), max(l.competencia) from LancamentoFinanceiro l
            where l.despesaRecorrenteId = :id
            """)
    List<Object[]> limitesGerados(@Param("id") Long id);
}
