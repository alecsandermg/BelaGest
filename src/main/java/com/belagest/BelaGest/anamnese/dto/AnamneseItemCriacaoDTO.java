package com.belagest.BelaGest.anamnese.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AnamneseItemCriacaoDTO(
        @NotBlank(message = "O código da pergunta é obrigatório")
        @Size(max = 60, message = "O código da pergunta deve ter no máximo 60 caracteres")
        String codigoPergunta,

        @NotBlank(message = "A pergunta é obrigatória")
        @Size(max = 255, message = "A pergunta deve ter no máximo 255 caracteres")
        String pergunta,

        @NotBlank(message = "A resposta é obrigatória")
        String resposta,

        String detalhes) {

    // Evita expor informações de saúde caso o objeto seja registrado em log
    @Override
    public String toString() {
        return "AnamneseItemCriacaoDTO[codigoPergunta=" + codigoPergunta + ", resposta=***, detalhes=***]";
    }
}
