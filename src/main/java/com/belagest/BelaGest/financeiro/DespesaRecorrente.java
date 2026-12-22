package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/**
 * Despesa recorrente mensal (tabela despesa_recorrente). {@code competenciaInicio} e
 * {@code competenciaFim} são sempre o primeiro dia do mês da primeira e da última competência
 * a gerar. As referências são colunas simples: a integridade entre usuárias vem das chaves
 * estrangeiras compostas da V7. Nunca é excluída, só desativada.
 */
@Entity
@Table(name = "despesa_recorrente")
public class DespesaRecorrente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false)
    private Long id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private Long usuarioId;

    // Sempre DESPESA (ck_recorrente_tipo); faz a chave composta recusar categorias de RECEITA
    @Column(name = "tipo", nullable = false, updatable = false, length = 10)
    private String tipo = "DESPESA";

    @Column(name = "categoria_id", nullable = false)
    private Long categoriaId;

    @Column(name = "descricao", nullable = false, length = 150)
    private String descricao;

    @Column(name = "valor", nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(name = "dia_vencimento", nullable = false)
    private short diaVencimento;

    @Column(name = "antecedencia_dias", nullable = false)
    private short antecedenciaDias;

    @Column(name = "competencia_inicio", nullable = false)
    private LocalDate competenciaInicio;

    @Column(name = "competencia_fim")
    private LocalDate competenciaFim;

    @Column(name = "ativa", nullable = false)
    private boolean ativa = true;

    @Column(name = "data_desativacao")
    private Instant dataDesativacao;

    @Column(name = "data_criacao", nullable = false, updatable = false)
    private Instant dataCriacao;

    @Column(name = "data_atualizacao", nullable = false)
    private Instant dataAtualizacao;

    @PrePersist
    protected void prePersist() {
        Instant agora = Instant.now();
        if (dataCriacao == null) {
            dataCriacao = agora;
        }
        if (dataAtualizacao == null) {
            dataAtualizacao = agora;
        }
    }

    @PreUpdate
    protected void preUpdate() {
        dataAtualizacao = Instant.now();
    }

    /** Data de vencimento da competência (primeiro dia do mês) segundo o dia configurado. */
    public LocalDate vencimentoDe(LocalDate competencia) {
        return competencia.withDayOfMonth(diaVencimento);
    }

    /** Primeiro dia em que a ocorrência da competência já deve existir. */
    public LocalDate geracaoDe(LocalDate competencia) {
        return vencimentoDe(competencia).minusDays(antecedenciaDias);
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

    public Long getCategoriaId() {
        return categoriaId;
    }

    public void setCategoriaId(Long categoriaId) {
        this.categoriaId = categoriaId;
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

    public int getDiaVencimento() {
        return diaVencimento;
    }

    public void setDiaVencimento(int diaVencimento) {
        this.diaVencimento = (short) diaVencimento;
    }

    public int getAntecedenciaDias() {
        return antecedenciaDias;
    }

    public void setAntecedenciaDias(int antecedenciaDias) {
        this.antecedenciaDias = (short) antecedenciaDias;
    }

    public LocalDate getCompetenciaInicio() {
        return competenciaInicio;
    }

    public void setCompetenciaInicio(LocalDate competenciaInicio) {
        this.competenciaInicio = competenciaInicio;
    }

    public LocalDate getCompetenciaFim() {
        return competenciaFim;
    }

    public void setCompetenciaFim(LocalDate competenciaFim) {
        this.competenciaFim = competenciaFim;
    }

    public boolean isAtiva() {
        return ativa;
    }

    public Instant getDataDesativacao() {
        return dataDesativacao;
    }

    /** Desativa mantendo ck_recorrente_desativacao (ativa = data_desativacao é nula). */
    public void desativar(Instant quando) {
        this.ativa = false;
        this.dataDesativacao = quando;
    }

    public Instant getDataCriacao() {
        return dataCriacao;
    }

    public Instant getDataAtualizacao() {
        return dataAtualizacao;
    }
}
