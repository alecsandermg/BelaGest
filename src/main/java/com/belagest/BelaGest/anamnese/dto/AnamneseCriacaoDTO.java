package com.belagest.BelaGest.anamnese.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Dados de uma nova ficha. A cliente vem da rota, a usuária do token, e a versão
 * e as datas são geradas pelo servidor: nenhum deles é aceito aqui.
 */
public record AnamneseCriacaoDTO(
        @NotNull(message = "A declaração de veracidade é obrigatória")
        @AssertTrue(message = "É necessário confirmar a declaração de veracidade")
        Boolean declaracaoVeracidade,

        @NotBlank(message = "A versão do aviso de privacidade é obrigatória")
        @Size(max = 30, message = "A versão do aviso de privacidade deve ter no máximo 30 caracteres")
        String versaoAvisoPrivacidade,

        @NotEmpty(message = "Informe ao menos uma resposta")
        List<@NotNull(message = "Resposta inválida") @Valid AnamneseItemCriacaoDTO> respostas) {

    // Evita expor respostas de saúde caso o objeto seja registrado em log
    @Override
    public String toString() {
        return "AnamneseCriacaoDTO[respostas=***]";
    }
}
