package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Despesa recorrente mensal; a proprietária nunca vem do corpo. {@code dataInicio} e
 * {@code dataFim} são datas civis: a primeira competência é a do primeiro vencimento nessa data
 * ou depois dela, e a última é a do último vencimento até {@code dataFim} (opcional). Sem
 * {@code antecedenciaDias}, usa 5.
 */
public record DespesaRecorrenteRequest(
        @NotBlank(message = "A descrição é obrigatória")
        @Size(max = 150, message = "A descrição deve ter no máximo 150 caracteres")
        String descricao,

        @NotNull(message = "O valor é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valor,

        @NotNull(message = "A categoria é obrigatória")
        Long categoriaId,

        @NotNull(message = "O dia de vencimento é obrigatório")
        @Min(value = 1, message = "O dia de vencimento deve estar entre 1 e 28")
        @Max(value = 28, message = "O dia de vencimento deve estar entre 1 e 28")
        Integer diaVencimento,

        @Min(value = 0, message = "A antecedência deve estar entre 0 e 28 dias")
        @Max(value = 28, message = "A antecedência deve estar entre 0 e 28 dias")
        Integer antecedenciaDias,

        @NotNull(message = "A data de início é obrigatória")
        LocalDate dataInicio,

        LocalDate dataFim) {
}
