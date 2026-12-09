package com.belagest.BelaGest.anamnese;

/** Anamnese inexistente ou de cliente pertencente a outra usuária (indistinguíveis para quem consulta). */
public class AnamneseNaoEncontradaException extends RuntimeException {

    public AnamneseNaoEncontradaException() {
        super("Anamnese não encontrada.");
    }
}
