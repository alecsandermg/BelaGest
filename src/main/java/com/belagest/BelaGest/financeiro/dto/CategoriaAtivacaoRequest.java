package com.belagest.BelaGest.financeiro.dto;

import jakarta.validation.constraints.NotNull;

public record CategoriaAtivacaoRequest(
        @NotNull(message = "O campo ativa é obrigatório")
        Boolean ativa) {
}
