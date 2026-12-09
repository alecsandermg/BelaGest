package com.belagest.BelaGest.anamnese;

import java.util.List;

import org.springframework.data.repository.Repository;

/** Apenas gravação e consulta (histórico imutável); não expõe update nem delete. */
public interface AnamneseRespostaRepository extends Repository<AnamneseResposta, Long> {

    <S extends AnamneseResposta> S save(S resposta);

    List<AnamneseResposta> findByAnamneseIdOrderByIdAsc(Long anamneseId);
}
