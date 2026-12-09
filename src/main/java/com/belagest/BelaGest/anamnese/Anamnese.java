package com.belagest.BelaGest.anamnese;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hibernate.annotations.Immutable;

import com.belagest.BelaGest.cliente.Cliente;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Ficha de anamnese finalizada. É imutável: após persistida, não é atualizada
 * nem removida; uma nova ficha é registrada como uma nova versão.
 */
@Entity
@Immutable
@Table(name = "anamnese",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_anamnese_cliente_versao",
                columnNames = { "cliente_id", "versao" }))
public class Anamnese {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_anamnese_cliente"))
    private Cliente cliente;

    @Column(name = "versao", nullable = false, updatable = false)
    private Integer versao;

    @Column(name = "data_envio", nullable = false, updatable = false)
    private LocalDateTime dataEnvio;

    @Column(name = "data_criacao", nullable = false, updatable = false)
    private LocalDateTime dataCriacao;

    @Column(name = "declaracao_veracidade", nullable = false, updatable = false)
    private Boolean declaracaoVeracidade;

    @Column(name = "data_confirmacao", nullable = false, updatable = false)
    private LocalDateTime dataConfirmacao;

    @Column(name = "versao_aviso_privacidade", nullable = false, updatable = false, length = 30)
    private String versaoAvisoPrivacidade;

    // Somente PERSIST: as respostas são gravadas junto com a ficha e nunca removidas em cascata
    @OneToMany(mappedBy = "anamnese", cascade = CascadeType.PERSIST)
    @OrderBy("id ASC")
    private List<AnamneseResposta> respostas = new ArrayList<>();

    @PrePersist
    protected void prePersist() {
        if (this.dataCriacao == null) {
            this.dataCriacao = LocalDateTime.now();
        }
    }

    public void adicionarResposta(AnamneseResposta resposta) {
        resposta.setAnamnese(this);
        this.respostas.add(resposta);
    }

    // Getters e Setters

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public void setCliente(Cliente cliente) {
        this.cliente = cliente;
    }

    public Integer getVersao() {
        return versao;
    }

    public void setVersao(Integer versao) {
        this.versao = versao;
    }

    public LocalDateTime getDataEnvio() {
        return dataEnvio;
    }

    public void setDataEnvio(LocalDateTime dataEnvio) {
        this.dataEnvio = dataEnvio;
    }

    public LocalDateTime getDataCriacao() {
        return dataCriacao;
    }

    public void setDataCriacao(LocalDateTime dataCriacao) {
        this.dataCriacao = dataCriacao;
    }

    public Boolean getDeclaracaoVeracidade() {
        return declaracaoVeracidade;
    }

    public void setDeclaracaoVeracidade(Boolean declaracaoVeracidade) {
        this.declaracaoVeracidade = declaracaoVeracidade;
    }

    public LocalDateTime getDataConfirmacao() {
        return dataConfirmacao;
    }

    public void setDataConfirmacao(LocalDateTime dataConfirmacao) {
        this.dataConfirmacao = dataConfirmacao;
    }

    public String getVersaoAvisoPrivacidade() {
        return versaoAvisoPrivacidade;
    }

    public void setVersaoAvisoPrivacidade(String versaoAvisoPrivacidade) {
        this.versaoAvisoPrivacidade = versaoAvisoPrivacidade;
    }

    public List<AnamneseResposta> getRespostas() {
        return Collections.unmodifiableList(respostas);
    }
}
