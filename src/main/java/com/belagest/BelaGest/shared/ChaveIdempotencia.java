package com.belagest.BelaGest.shared;

import java.util.UUID;

/** Leitura do cabeçalho Idempotency-Key, obrigatório nas operações que registram dinheiro. */
public final class ChaveIdempotencia {

    public static final String CABECALHO = "Idempotency-Key";

    private ChaveIdempotencia() {
    }

    public static UUID exigir(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new ChaveIdempotenciaInvalidaException("O cabeçalho Idempotency-Key é obrigatório.");
        }
        try {
            return UUID.fromString(valor.trim());
        }
        catch (IllegalArgumentException ex) {
            throw new ChaveIdempotenciaInvalidaException("O cabeçalho Idempotency-Key deve ser um UUID válido.");
        }
    }
}
