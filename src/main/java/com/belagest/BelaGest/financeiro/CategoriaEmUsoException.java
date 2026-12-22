package com.belagest.BelaGest.financeiro;

/** A categoria é usada por uma despesa recorrente ativa e não pode ser desativada. */
public class CategoriaEmUsoException extends RuntimeException {

    public CategoriaEmUsoException() {
        super("A categoria é usada por uma despesa recorrente ativa e não pode ser desativada.");
    }
}
