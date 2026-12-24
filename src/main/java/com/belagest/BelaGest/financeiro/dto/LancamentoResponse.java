package com.belagest.BelaGest.financeiro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import com.belagest.BelaGest.financeiro.FormaPagamento;
import com.belagest.BelaGest.financeiro.StatusLancamento;
import com.belagest.BelaGest.financeiro.TipoLancamento;

/**
 * {@code clienteId} e {@code clienteNome} vêm do agendamento quando há um, ou do cliente
 * avulso. Em estornos, categoria, agendamento e cliente são os da receita de {@code origemId}.
 * {@code corrigeId} só existe em receitas compensatórias (o estorno que corrigem). Datas de
 * negócio são civis (America/Sao_Paulo); instantes saem com offset.
 */
public record LancamentoResponse(
        Long id,
        TipoLancamento tipo,
        StatusLancamento status,
        Long categoriaId,
        String categoriaNome,
        Long agendamentoId,
        Long clienteId,
        String clienteNome,
        String descricao,
        BigDecimal valor,
        LocalDate dataVencimento,
        LocalDate dataPagamento,
        FormaPagamento formaPagamento,
        String motivoCancelamento,
        OffsetDateTime dataCancelamento,
        String observacoes,
        OffsetDateTime dataCriacao,
        OffsetDateTime dataAtualizacao,
        Long origemId,
        Long corrigeId,
        Long despesaRecorrenteId,
        LocalDate competencia) {
}
