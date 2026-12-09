package com.belagest.BelaGest.anamnese;

/** Dados da ficha que violam as regras de negócio. A mensagem nunca contém respostas de saúde. */
public class AnamneseInvalidaException extends RuntimeException {

    public AnamneseInvalidaException(String mensagem) {
        super(mensagem);
    }
}
