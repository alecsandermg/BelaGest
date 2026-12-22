package com.belagest.BelaGest.financeiro.dto;

import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.FormaPagamento;

import jakarta.validation.constraints.NotNull;

public record PagamentoRequest(
        @NotNull(message = "A data do pagamento é obrigatória")
        LocalDate dataPagamento,

        @NotNull(message = "A forma de pagamento é obrigatória")
        FormaPagamento formaPagamento) {
}
