package com.belagest.BelaGest.shared;

/** Cabeçalho Idempotency-Key ausente ou que não é um UUID (HTTP 400). */
public class ChaveIdempotenciaInvalidaException extends RuntimeException {

    public ChaveIdempotenciaInvalidaException(String mensagem) {
        super(mensagem);
    }
}
