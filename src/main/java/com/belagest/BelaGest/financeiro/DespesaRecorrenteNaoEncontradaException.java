package com.belagest.BelaGest.financeiro;

/** Despesa recorrente inexistente ou de outra usuária (HTTP 404). */
public class DespesaRecorrenteNaoEncontradaException extends RuntimeException {

    public DespesaRecorrenteNaoEncontradaException() {
        super("Despesa recorrente não encontrada.");
    }
}
