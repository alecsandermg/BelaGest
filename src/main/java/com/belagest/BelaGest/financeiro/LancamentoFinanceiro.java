package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Lançamento financeiro (receita ou despesa nesta etapa). As referências são colunas simples:
 * a integridade entre usuárias é garantida pelas chaves estrangeiras compostas da V7. Mudanças
 * de estado são feitas por UPDATEs condicionais no repositório, nunca por dirty checking.
 */
@Entity
@Table(name = "lancamento_financeiro")
public class LancamentoFinanceiro {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false)
    private Long id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private Long usuarioId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo", nullable = false, updatable = false, length = 10)
    private TipoLancamento tipo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private StatusLancamento status;

    @Column(name = "categoria_id")
    private Long categoriaId;

    @Column(name = "agendamento_id", updatable = false)
    private Long agendamentoId;

    @Column(name = "cliente_id")
    private Long clienteId;

    // Estorno: receita de origem (categoria, agendamento e cliente vêm dela)
    @Column(name = "origem_id", updatable = false)
    private Long origemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_origem", updatable = false, length = 10)
    private TipoLancamento tipoOrigem;

    // Receita compensatória: estorno que ela corrige
    @Column(name = "corrige_id", updatable = false)
    private Long corrigeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_corrigido", updatable = false, length = 10)
    private TipoLancamento tipoCorrigido;

    // Despesa gerada por uma recorrência e o mês de competência (primeiro dia do mês)
    @Column(name = "despesa_recorrente_id", updatable = false)
    private Long despesaRecorrenteId;

    @Column(name = "competencia", updatable = false)
    private LocalDate competencia;

    @Column(name = "descricao", nullable = false, length = 150)
    private String descricao;

    @Column(name = "valor", nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(name = "data_vencimento")
    private LocalDate dataVencimento;

    @Column(name = "data_pagamento")
    private LocalDate dataPagamento;

    @Enumerated(EnumType.STRING)
    @Column(name = "forma_pagamento", length = 20)
    private FormaPagamento formaPagamento;

    @Column(name = "motivo_cancelamento", length = 500)
    private String motivoCancelamento;

    @Column(name = "data_cancelamento")
    private Instant dataCancelamento;

    @Column(name = "observacoes", columnDefinition = "TEXT")
    private String observacoes;

    @Column(name = "chave_idempotencia")
    private UUID chaveIdempotencia;

    @Column(name = "data_criacao", nullable = false, updatable = false)
    private Instant dataCriacao;

    @Column(name = "data_atualizacao", nullable = false)
    private Instant dataAtualizacao;

    @PrePersist
    protected void prePersist() {
        Instant agora = Instant.now();
        if (this.dataCriacao == null) {
            this.dataCriacao = agora;
        }
        if (this.dataAtualizacao == null) {
            this.dataAtualizacao = agora;
        }
    }

    public Long getId() {
        return id;
    }

    public Long getUsuarioId() {
        return usuarioId;
    }

    public void setUsuarioId(Long usuarioId) {
        this.usuarioId = usuarioId;
    }

    public TipoLancamento getTipo() {
        return tipo;
    }

    public void setTipo(TipoLancamento tipo) {
        this.tipo = tipo;
    }

    public StatusLancamento getStatus() {
        return status;
    }

    public void setStatus(StatusLancamento status) {
        this.status = status;
    }

    public Long getCategoriaId() {
        return categoriaId;
    }

    public void setCategoriaId(Long categoriaId) {
        this.categoriaId = categoriaId;
    }

    public Long getAgendamentoId() {
        return agendamentoId;
    }

    public void setAgendamentoId(Long agendamentoId) {
        this.agendamentoId = agendamentoId;
    }

    public Long getClienteId() {
        return clienteId;
    }

    public void setClienteId(Long clienteId) {
        this.clienteId = clienteId;
    }

    public Long getOrigemId() {
        return origemId;
    }

    /** Aponta o estorno para a receita de origem; o tipo da origem é sempre RECEITA. */
    public void setOrigemId(Long origemId) {
        this.origemId = origemId;
        this.tipoOrigem = origemId == null ? null : TipoLancamento.RECEITA;
    }

    public Long getCorrigeId() {
        return corrigeId;
    }

    /** Aponta a receita compensatória para o estorno que ela corrige; o tipo é sempre ESTORNO. */
    public void setCorrigeId(Long corrigeId) {
        this.corrigeId = corrigeId;
        this.tipoCorrigido = corrigeId == null ? null : TipoLancamento.ESTORNO;
    }

    public Long getDespesaRecorrenteId() {
        return despesaRecorrenteId;
    }

    public LocalDate getCompetencia() {
        return competencia;
    }

    public String getDescricao() {
        return descricao;
    }

    public void setDescricao(String descricao) {
        this.descricao = descricao;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public void setValor(BigDecimal valor) {
        this.valor = valor;
    }

    public LocalDate getDataVencimento() {
        return dataVencimento;
    }

    public void setDataVencimento(LocalDate dataVencimento) {
        this.dataVencimento = dataVencimento;
    }

    public LocalDate getDataPagamento() {
        return dataPagamento;
    }

    public void setDataPagamento(LocalDate dataPagamento) {
        this.dataPagamento = dataPagamento;
    }

    public FormaPagamento getFormaPagamento() {
        return formaPagamento;
    }

    public void setFormaPagamento(FormaPagamento formaPagamento) {
        this.formaPagamento = formaPagamento;
    }

    public String getMotivoCancelamento() {
        return motivoCancelamento;
    }

    public Instant getDataCancelamento() {
        return dataCancelamento;
    }

    public String getObservacoes() {
        return observacoes;
    }

    public void setObservacoes(String observacoes) {
        this.observacoes = observacoes;
    }

    public UUID getChaveIdempotencia() {
        return chaveIdempotencia;
    }

    public void setChaveIdempotencia(UUID chaveIdempotencia) {
        this.chaveIdempotencia = chaveIdempotencia;
    }

    public Instant getDataCriacao() {
        return dataCriacao;
    }

    public Instant getDataAtualizacao() {
        return dataAtualizacao;
    }
}
