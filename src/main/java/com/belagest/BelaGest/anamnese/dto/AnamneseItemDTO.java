package com.belagest.BelaGest.anamnese.dto;

public record AnamneseItemDTO(
        String codigoPergunta,
        String pergunta,
        String resposta,
        String detalhes) {

    // Evita expor informações de saúde caso o objeto seja registrado em log
    @Override
    public String toString() {
        return "AnamneseItemDTO[codigoPergunta=" + codigoPergunta + ", resposta=***, detalhes=***]";
    }
}
