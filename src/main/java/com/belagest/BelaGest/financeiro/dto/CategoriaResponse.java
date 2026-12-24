package com.belagest.BelaGest.financeiro.dto;

import java.time.OffsetDateTime;

import com.belagest.BelaGest.financeiro.TipoCategoria;

/** Datas em ISO-8601 com offset de America/Sao_Paulo, como nas demais respostas da API. */
public record CategoriaResponse(
        Long id,
        String nome,
        TipoCategoria tipo,
        boolean ativa,
        OffsetDateTime dataCriacao,
        OffsetDateTime dataAtualizacao) {
}
