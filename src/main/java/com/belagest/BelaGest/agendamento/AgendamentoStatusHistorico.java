package com.belagest.BelaGest.agendamento;

import java.time.Instant;

import org.hibernate.annotations.Immutable;

import com.belagest.BelaGest.usuario.Usuario;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Immutable
@Table(name = "agendamento_status_historico")
public class AgendamentoStatusHistorico {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "agendamento_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_agendamento_status_historico_agendamento"))
    private Agendamento agendamento;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_anterior", length = 20, updatable = false)
    private AgendamentoStatus statusAnterior;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_novo", nullable = false, length = 20, updatable = false)
    private AgendamentoStatus statusNovo;

    @Column(name = "motivo", columnDefinition = "TEXT", updatable = false)
    private String motivo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "alterado_por_usuario_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_agendamento_status_historico_usuario"))
    private Usuario alteradoPorUsuario;

    @Column(name = "data_alteracao", nullable = false, updatable = false)
    private Instant dataAlteracao;

    @PrePersist
    protected void prePersist() {
        if (this.dataAlteracao == null) {
            this.dataAlteracao = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Agendamento getAgendamento() {
        return agendamento;
    }

    public void setAgendamento(Agendamento agendamento) {
        this.agendamento = agendamento;
    }

    public AgendamentoStatus getStatusAnterior() {
        return statusAnterior;
    }

    public void setStatusAnterior(AgendamentoStatus statusAnterior) {
        this.statusAnterior = statusAnterior;
    }

    public AgendamentoStatus getStatusNovo() {
        return statusNovo;
    }

    public void setStatusNovo(AgendamentoStatus statusNovo) {
        this.statusNovo = statusNovo;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }

    public Usuario getAlteradoPorUsuario() {
        return alteradoPorUsuario;
    }

    public void setAlteradoPorUsuario(Usuario alteradoPorUsuario) {
        this.alteradoPorUsuario = alteradoPorUsuario;
    }

    public Instant getDataAlteracao() {
        return dataAlteracao;
    }

    public void setDataAlteracao(Instant dataAlteracao) {
        this.dataAlteracao = dataAlteracao;
    }
}
