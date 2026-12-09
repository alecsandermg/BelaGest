package com.belagest.BelaGest.anamnese.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AnamneseDetalheDTO(
        Long id,
        Long clienteId,
        Integer versao,
        LocalDateTime dataEnvio,
        LocalDateTime dataCriacao,
        Boolean declaracaoVeracidade,
        LocalDateTime dataConfirmacao,
        String versaoAvisoPrivacidade,
        List<AnamneseItemDTO> respostas) {

    // Evita expor respostas de saúde caso o objeto seja registrado em log
    @Override
    public String toString() {
        return "AnamneseDetalheDTO[id=" + id + ", versao=" + versao + ", respostas=***]";
    }
}
