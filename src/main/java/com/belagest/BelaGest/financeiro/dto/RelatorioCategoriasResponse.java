package com.belagest.BelaGest.financeiro.dto;

import java.time.LocalDate;
import java.util.List;

/** Totais por categoria e tipo no período [inicio, fim]; ordenado por tipo e nome da categoria. */
public record RelatorioCategoriasResponse(
        LocalDate inicio,
        LocalDate fim,
        List<CategoriaRelatorioResponse> categorias) {
}
