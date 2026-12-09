package com.belagest.BelaGest.cliente;

/** Cliente inexistente ou pertencente a outra usuária (indistinguíveis para quem consulta). */
public class ClienteNaoEncontradoException extends RuntimeException {

    public ClienteNaoEncontradoException() {
        super("Cliente não encontrado.");
    }
}
