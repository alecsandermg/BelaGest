package com.belagest.BelaGest.financeiro;

/** Já existe categoria com o mesmo nome (sem diferenciar maiúsculas) para a usuária e o tipo. */
public class CategoriaNomeDuplicadoException extends RuntimeException {

    public CategoriaNomeDuplicadoException() {
        super("Já existe uma categoria com este nome.");
    }
}
