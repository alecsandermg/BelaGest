package com.belagest.BelaGest.financeiro.dto;

import com.belagest.BelaGest.financeiro.TipoCategoria;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Renomeação. O tipo é opcional e existe só para que uma tentativa de alterá-lo seja rejeitada
 * explicitamente, em vez de ignorada em silêncio.
 */
public record CategoriaAtualizacaoRequest(
        @NotBlank(message = "O nome é obrigatório")
        @Size(max = 80, message = "O nome deve ter no máximo 80 caracteres")
        String nome,

        TipoCategoria tipo) {
}
