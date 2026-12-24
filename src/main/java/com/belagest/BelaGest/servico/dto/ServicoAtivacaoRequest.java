package com.belagest.BelaGest.servico.dto;

import jakarta.validation.constraints.NotNull;

public record ServicoAtivacaoRequest(
        @NotNull(message = "O campo ativo é obrigatório")
        Boolean ativo) {
}
