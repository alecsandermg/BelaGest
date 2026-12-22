package com.belagest.BelaGest.financeiro;

/** Agendamento ou cliente referenciado não existe para a usuária autenticada. */
public class ReferenciaNaoEncontradaException extends RuntimeException {

    public ReferenciaNaoEncontradaException(String mensagem) {
        super(mensagem);
    }
}
