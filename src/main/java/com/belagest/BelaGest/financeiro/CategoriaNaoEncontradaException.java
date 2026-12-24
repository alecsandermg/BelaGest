package com.belagest.BelaGest.financeiro;

public class CategoriaNaoEncontradaException extends RuntimeException {

    public CategoriaNaoEncontradaException() {
        super("Categoria financeira não encontrada.");
    }
}
