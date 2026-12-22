package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * {@code competenciaInicio} e {@code competenciaFim} são o primeiro dia do mês da primeira e da
 * última competência a gerar ({@code competenciaFim} nulo = sem data final).
 */
public record DespesaRecorrenteResponse(
        Long id,
        String descricao,
        BigDecimal valor,
        Long categoriaId,
        String categoriaNome,
        int diaVencimento,
        int antecedenciaDias,
        LocalDate competenciaInicio,
        LocalDate competenciaFim,
        boolean ativa,
        OffsetDateTime dataDesativacao,
        OffsetDateTime dataCriacao,
        OffsetDateTime dataAtualizacao) {
}
