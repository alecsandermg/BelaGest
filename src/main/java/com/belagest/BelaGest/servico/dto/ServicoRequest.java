package com.belagest.BelaGest.servico.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Dados editáveis do serviço; a proprietária nunca vem do corpo da requisição. */
public record ServicoRequest(
        @NotBlank(message = "O nome é obrigatório")
        @Size(max = 120, message = "O nome deve ter no máximo 120 caracteres")
        String nome,

        String descricao,

        @NotNull(message = "O preço é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O preço deve ser maior que zero")
        // 8 inteiros: é o limite real da coluna NUMERIC(10,2)
        @Digits(integer = 8, fraction = 2,
                message = "O preço deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal preco,

        @NotNull(message = "A duração é obrigatória")
        @Positive(message = "A duração deve ser maior que zero")
        Integer duracaoMinutos) {
}
