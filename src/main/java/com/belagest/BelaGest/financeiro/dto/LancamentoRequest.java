package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.belagest.BelaGest.financeiro.FormaPagamento;
import com.belagest.BelaGest.financeiro.StatusLancamento;
import com.belagest.BelaGest.financeiro.TipoLancamento;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Novo lançamento de receita ou despesa. A proprietária nunca vem do corpo. Sem {@code status},
 * o lançamento é criado como PENDENTE. Se houver {@code agendamentoId}, o cliente é o do
 * agendamento e {@code clienteId} não pode ser informado.
 */
public record LancamentoRequest(
        @NotNull(message = "O tipo é obrigatório")
        TipoLancamento tipo,

        StatusLancamento status,

        @NotNull(message = "A categoria é obrigatória")
        Long categoriaId,

        @NotBlank(message = "A descrição é obrigatória")
        @Size(max = 150, message = "A descrição deve ter no máximo 150 caracteres")
        String descricao,

        @NotNull(message = "O valor é obrigatório")
        @DecimalMin(value = "0", inclusive = false, message = "O valor deve ser maior que zero")
        @Digits(integer = 8, fraction = 2,
                message = "O valor deve ter no máximo 8 dígitos inteiros e 2 casas decimais")
        BigDecimal valor,

        LocalDate dataVencimento,

        LocalDate dataPagamento,

        FormaPagamento formaPagamento,

        @Size(max = 1000, message = "As observações devem ter no máximo 1000 caracteres")
        String observacoes,

        Long agendamentoId,

        Long clienteId) {
}
