package com.belagest.BelaGest.financeiro;

/** Dados do lançamento inválidos segundo as regras financeiras (HTTP 400). */
public class LancamentoInvalidoException extends RuntimeException {

    public LancamentoInvalidoException(String mensagem) {
        super(mensagem);
    }
}
