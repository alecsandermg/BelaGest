package com.belagest.BelaGest.financeiro;

public class LancamentoNaoEncontradoException extends RuntimeException {

    public LancamentoNaoEncontradoException() {
        super("Lançamento não encontrado.");
    }
}
