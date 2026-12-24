package com.belagest.BelaGest.financeiro;

import java.time.LocalDate;

/** Filtros opcionais da listagem; todos combinados com E. Intervalos são inclusivos. */
public record LancamentoFiltro(
        TipoLancamento tipo,
        StatusLancamento status,
        Long categoriaId,
        Long clienteId,
        Long agendamentoId,
        LocalDate vencimentoInicio,
        LocalDate vencimentoFim,
        LocalDate pagamentoInicio,
        LocalDate pagamentoFim) {
}
