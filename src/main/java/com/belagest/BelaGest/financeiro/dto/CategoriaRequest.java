package com.belagest.BelaGest.financeiro.dto;

import com.belagest.BelaGest.financeiro.TipoCategoria;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Dados de uma nova categoria; a proprietária nunca vem do corpo da requisição. */
public record CategoriaRequest(
        @NotBlank(message = "O nome é obrigatório")
        @Size(max = 80, message = "O nome deve ter no máximo 80 caracteres")
        String nome,

        @NotNull(message = "O tipo é obrigatório")
        TipoCategoria tipo) {
}
