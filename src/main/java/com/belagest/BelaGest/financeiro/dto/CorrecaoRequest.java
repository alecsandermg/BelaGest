package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.FormaPagamento;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Correção de um estorno incorreto, identificado na URL: gera uma nova receita paga. O valor
 * precisa ser igual ao do estorno; data e forma são as do recebimento efetivo da correção.
 */
public record CorrecaoRequest(
        @NotNull(message = "O valor da correção é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor da correção deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor da correção deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valorCorrecao,

        @NotNull(message = "A data do pagamento da correção é obrigatória")
        LocalDate dataPagamentoCorrecao,

        @NotNull(message = "A forma de pagamento da correção é obrigatória")
        FormaPagamento formaPagamentoCorrecao) {
}
