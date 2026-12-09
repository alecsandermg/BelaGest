package com.belagest.BelaGest.cliente;

/** A cliente possui fichas de anamnese, que são imutáveis e preservadas no histórico. */
public class ClienteComAnamneseException extends RuntimeException {

    public ClienteComAnamneseException() {
        super("Não é possível excluir esta cliente porque ela possui registros associados.");
    }
}
