package com.belagest.BelaGest.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * Propriedades da geração de despesas recorrentes (prefixo belagest.recorrencia).
 * O limite protege cada execução de um backfill sem fim; o que sobra é gerado nas execuções seguintes.
 */
@Validated
@ConfigurationProperties("belagest.recorrencia")
public record RecorrenciaProperties(
        @DefaultValue("200")
        @Positive(message = "belagest.recorrencia.max-ocorrencias-por-execucao deve ser maior que zero")
        int maxOcorrenciasPorExecucao) {
}
