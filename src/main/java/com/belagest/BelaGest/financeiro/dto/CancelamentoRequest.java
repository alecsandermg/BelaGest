package com.belagest.BelaGest.financeiro.dto;

import jakarta.validation.constraints.Size;

public record CancelamentoRequest(
        @Size(max = 500, message = "O motivo deve ter no máximo 500 caracteres")
        String motivo) {
}
