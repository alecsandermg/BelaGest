package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;

import com.belagest.BelaGest.servico.Servico;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "agendamento_servico",
        uniqueConstraints = @UniqueConstraint(name = "uk_agendamento_servico",
                columnNames = { "agendamento_id", "servico_id" }))
public class AgendamentoServico {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "agendamento_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_agendamento_servico_agendamento"))
    private Agendamento agendamento;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "servico_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_agendamento_servico_servico"))
    private Servico servico;

    @Column(name = "preco_aplicado", nullable = false, precision = 10, scale = 2)
    private BigDecimal precoAplicado;

    @Column(name = "duracao_aplicada", nullable = false)
    private Integer duracaoAplicada;

    public Long getId() {
        return id;
    }

    public Agendamento getAgendamento() {
        return agendamento;
    }

    public void setAgendamento(Agendamento agendamento) {
        this.agendamento = agendamento;
    }

    public Servico getServico() {
        return servico;
    }

    public void setServico(Servico servico) {
        this.servico = servico;
    }

    public BigDecimal getPrecoAplicado() {
        return precoAplicado;
    }

    public void setPrecoAplicado(BigDecimal precoAplicado) {
        this.precoAplicado = precoAplicado;
    }

    public Integer getDuracaoAplicada() {
        return duracaoAplicada;
    }

    public void setDuracaoAplicada(Integer duracaoAplicada) {
        this.duracaoAplicada = duracaoAplicada;
    }
}
