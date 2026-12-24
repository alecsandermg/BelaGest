package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Resumo do período [inicio, fim] (datas civis de America/Sao_Paulo). Receita, despesas e
 * estornos são os valores PAGOS pela data de pagamento. O resultado líquido é
 * receitaBruta - despesasOperacionais - estornos: a receita bruta não desconta estornos e os
 * estornos não entram nas despesas. Os valores a receber e a pagar são o saldo em aberto
 * (PENDENTE) na data de hoje, independentemente do período; "vencido" é vencimento anterior a hoje.
 */
public record ResumoFinanceiroResponse(
        LocalDate inicio,
        LocalDate fim,
        BigDecimal receitaBruta,
        BigDecimal despesasOperacionais,
        BigDecimal estornos,
        BigDecimal resultadoLiquido,
        BigDecimal aReceberPendente,
        BigDecimal aPagarPendente,
        BigDecimal aReceberVencido,
        BigDecimal aPagarVencido) {
}
