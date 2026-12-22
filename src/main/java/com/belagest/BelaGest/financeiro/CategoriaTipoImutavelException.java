package com.belagest.BelaGest.financeiro;

/** O tipo de uma categoria não pode ser alterado depois da criação. */
public class CategoriaTipoImutavelException extends RuntimeException {

    public CategoriaTipoImutavelException() {
        super("O tipo da categoria não pode ser alterado.");
    }
}
