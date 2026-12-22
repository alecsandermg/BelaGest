package com.belagest.BelaGest.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Propriedades do JWT (prefixo belagest.jwt). O segredo nunca possui valor padrão
 * em produção e é validado na inicialização. As mensagens de validação não
 * incluem o valor do segredo.
 */
@Validated
@ConfigurationProperties("belagest.jwt")
public record JwtProperties(
        @NotBlank(message = "belagest.jwt.secret é obrigatório (variável de ambiente JWT_SECRET)") String secret,
        @NotBlank(message = "belagest.jwt.issuer é obrigatório") String issuer,
        @NotNull(message = "belagest.jwt.access-token-ttl é obrigatório") Duration accessTokenTtl) {

    public static final int TAMANHO_MINIMO_SEGREDO_BYTES = 32;

    @AssertTrue(message = "belagest.jwt.secret ausente ou curto: defina JWT_SECRET com ao menos 32 bytes (256 bits)")
    public boolean isSecretComTamanhoMinimo() {
        return secret == null
                || secret.getBytes(StandardCharsets.UTF_8).length >= TAMANHO_MINIMO_SEGREDO_BYTES;
    }

    @AssertTrue(message = "belagest.jwt.access-token-ttl deve ser maior que zero")
    public boolean isAccessTokenTtlPositivo() {
        return accessTokenTtl == null
                || (!accessTokenTtl.isNegative() && !accessTokenTtl.isZero());
    }

    @Override
    public String toString() {
        return "JwtProperties[secret=***, issuer=" + issuer + ", accessTokenTtl=" + accessTokenTtl + "]";
    }
}
