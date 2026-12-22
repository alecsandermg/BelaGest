package com.belagest.BelaGest.shared;

/** A mesma chave de idempotência foi usada em outra requisição (HTTP 409). */
public class ChaveIdempotenciaReutilizadaException extends RuntimeException {

    public ChaveIdempotenciaReutilizadaException() {
        super("A chave de idempotência já foi usada em outra requisição.");
    }
}
