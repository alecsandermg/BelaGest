package com.belagest.BelaGest.anamnese;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Apenas gravação e consulta: fichas finalizadas são imutáveis, por isso este
 * repositório não herda de JpaRepository e não expõe update nem delete.
 */
public interface AnamneseRepository extends Repository<Anamnese, Long> {

    <S extends Anamnese> S save(S anamnese);

    Optional<Anamnese> findByIdAndClienteUsuarioId(Long id, Long usuarioId);

    Optional<Anamnese> findByClienteIdAndVersaoAndClienteUsuarioId(
            Long clienteId, Integer versao, Long usuarioId);

    List<Anamnese> findByClienteIdOrderByVersaoDesc(Long clienteId);

    boolean existsByClienteId(Long clienteId);

    Optional<Anamnese> findFirstByClienteIdOrderByVersaoDesc(Long clienteId);
}
