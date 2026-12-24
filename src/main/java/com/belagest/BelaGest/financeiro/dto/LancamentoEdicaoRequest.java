package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.TipoLancamento;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Edição de lançamento pendente (substitui todos os campos editáveis). {@code tipo} e
 * {@code agendamentoId} são opcionais e existem só para recusar, com erro explícito, qualquer
 * tentativa de alterá-los.
 */
public record LancamentoEdicaoRequest(
        @NotBlank(message = "A descrição é obrigatória")
        @Size(max = 150, message = "A descrição deve ter no máximo 150 caracteres")
        String descricao,

        @NotNull(message = "O valor é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valor,

        @NotNull(message = "O vencimento é obrigatório")
        LocalDate dataVencimento,

        @NotNull(message = "A categoria é obrigatória")
        Long categoriaId,

        @Size(max = 1000, message = "As observações devem ter no máximo 1000 caracteres")
        String observacoes,

        Long clienteId,

        TipoLancamento tipo,

        Long agendamentoId) {
}
