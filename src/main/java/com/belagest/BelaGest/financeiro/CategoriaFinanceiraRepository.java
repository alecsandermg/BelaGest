package com.belagest.BelaGest.financeiro;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Sem operações de exclusão de propósito: categorias nunca são removidas fisicamente.
 * Toda consulta é restrita à usuária proprietária.
 */
public interface CategoriaFinanceiraRepository extends Repository<CategoriaFinanceira, Long> {

    <S extends CategoriaFinanceira> S save(S categoria);

    <S extends CategoriaFinanceira> S saveAndFlush(S categoria);

    <S extends CategoriaFinanceira> List<S> saveAll(Iterable<S> categorias);

    Optional<CategoriaFinanceira> findByIdAndUsuarioId(Long id, Long usuarioId);

    boolean existsByUsuarioId(Long usuarioId);

    @Query("""
            select c from CategoriaFinanceira c
            where c.usuario.id = :usuarioId
              and (:incluirInativas = true or c.ativa = true)
            order by c.tipo desc, lower(c.nome), c.id
            """)
    List<CategoriaFinanceira> listar(@Param("usuarioId") Long usuarioId,
            @Param("incluirInativas") boolean incluirInativas);

    @Query("""
            select c from CategoriaFinanceira c
            where c.usuario.id = :usuarioId and c.tipo = :tipo
              and (:incluirInativas = true or c.ativa = true)
            order by lower(c.nome), c.id
            """)
    List<CategoriaFinanceira> listarPorTipo(@Param("usuarioId") Long usuarioId, @Param("tipo") TipoCategoria tipo,
            @Param("incluirInativas") boolean incluirInativas);

    /** Mesmo critério do índice único (usuária, tipo, lower(nome)); {@code ignorarId} exclui a própria categoria. */
    @Query("""
            select count(c) > 0 from CategoriaFinanceira c
            where c.usuario.id = :usuarioId and c.tipo = :tipo and lower(c.nome) = lower(:nome)
              and c.id <> :ignorarId
            """)
    boolean existeNome(@Param("usuarioId") Long usuarioId, @Param("tipo") TipoCategoria tipo,
            @Param("nome") String nome, @Param("ignorarId") Long ignorarId);

    @Query(nativeQuery = true, value = """
            select count(*) from despesa_recorrente
            where usuario_id = :usuarioId and categoria_id = :categoriaId and ativa
            """)
    long contarRecorrenciasAtivas(@Param("usuarioId") Long usuarioId, @Param("categoriaId") Long categoriaId);
}
