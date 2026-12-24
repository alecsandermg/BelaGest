package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.FormaPagamento;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Estorno (total ou parcial) de uma receita paga, identificada na URL. Data e forma são as da
 * devolução, independentes das do pagamento original. A proprietária vem sempre do JWT.
 */
public record EstornoRequest(
        @NotNull(message = "O valor do estorno é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor do estorno deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor do estorno deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valorEstorno,

        @NotNull(message = "A data do pagamento do estorno é obrigatória")
        LocalDate dataPagamentoEstorno,

        @NotNull(message = "A forma de pagamento do estorno é obrigatória")
        FormaPagamento formaPagamentoEstorno) {
}
