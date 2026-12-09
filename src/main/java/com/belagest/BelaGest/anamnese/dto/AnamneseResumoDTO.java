package com.belagest.BelaGest.anamnese.dto;

import java.time.LocalDateTime;

/** Item do histórico: não inclui as respostas (dados de saúde), que são lidas por versão. */
public record AnamneseResumoDTO(
        Long id,
        Integer versao,
        LocalDateTime dataEnvio,
        LocalDateTime dataConfirmacao,
        String versaoAvisoPrivacidade) {
}
