package com.belagest.BelaGest.agendamento.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.integracao.EstornoSolicitado;
import com.belagest.BelaGest.financeiro.integracao.FormaPagamentoEstorno;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * Estorno de uma receita paga do agendamento, feito junto com o cancelamento. Data e forma são as
 * da devolução efetiva. Uma mesma receita pode aparecer em vários itens (estornos parciais).
 */
public record EstornoCancelamentoRequest(
        @NotNull(message = "A receita a estornar é obrigatória")
        Long receitaId,

        @NotNull(message = "O valor do estorno é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor do estorno deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor do estorno deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valorEstorno,

        @NotNull(message = "A data do pagamento do estorno é obrigatória")
        LocalDate dataPagamentoEstorno,

        @NotNull(message = "A forma de pagamento do estorno é obrigatória")
        FormaPagamentoEstorno formaPagamentoEstorno) {

    public EstornoSolicitado paraSolicitacao() {
        return new EstornoSolicitado(receitaId, valorEstorno, dataPagamentoEstorno, formaPagamentoEstorno);
    }
}
