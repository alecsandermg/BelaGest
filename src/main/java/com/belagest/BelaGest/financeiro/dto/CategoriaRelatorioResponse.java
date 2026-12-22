package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;

import com.belagest.BelaGest.financeiro.TipoCategoria;

/**
 * Totais pagos de uma categoria no período. {@code estornos} só existe em categorias de RECEITA:
 * é a soma dos estornos das receitas originais da categoria. {@code resultado} = totalPago - estornos.
 */
public record CategoriaRelatorioResponse(
        Long categoriaId,
        String categoriaNome,
        TipoCategoria tipo,
        BigDecimal totalPago,
        BigDecimal estornos,
        BigDecimal resultado) {
}
