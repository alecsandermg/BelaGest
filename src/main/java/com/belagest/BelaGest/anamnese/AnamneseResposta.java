package com.belagest.BelaGest.anamnese;

import org.hibernate.annotations.Immutable;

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

/** Resposta de uma pergunta da anamnese. Imutável, como a ficha a que pertence. */
@Entity
@Immutable
@Table(name = "anamnese_resposta",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_anamnese_resposta_anamnese_codigo",
                columnNames = { "anamnese_id", "codigo_pergunta" }))
public class AnamneseResposta {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "anamnese_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_anamnese_resposta_anamnese"))
    private Anamnese anamnese;

    @Column(name = "codigo_pergunta", nullable = false, updatable = false, length = 60)
    private String codigoPergunta;

    @Column(name = "pergunta", nullable = false, updatable = false, length = 255)
    private String pergunta;

    @Column(name = "resposta", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String resposta;

    @Column(name = "detalhes", updatable = false, columnDefinition = "TEXT")
    private String detalhes;

    // Getters e Setters

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Anamnese getAnamnese() {
        return anamnese;
    }

    public void setAnamnese(Anamnese anamnese) {
        this.anamnese = anamnese;
    }

    public String getCodigoPergunta() {
        return codigoPergunta;
    }

    public void setCodigoPergunta(String codigoPergunta) {
        this.codigoPergunta = codigoPergunta;
    }

    public String getPergunta() {
        return pergunta;
    }

    public void setPergunta(String pergunta) {
        this.pergunta = pergunta;
    }

    public String getResposta() {
        return resposta;
    }

    public void setResposta(String resposta) {
        this.resposta = resposta;
    }

    public String getDetalhes() {
        return detalhes;
    }

    public void setDetalhes(String detalhes) {
        this.detalhes = detalhes;
    }
}
