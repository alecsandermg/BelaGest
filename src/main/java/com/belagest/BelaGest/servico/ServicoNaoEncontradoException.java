package com.belagest.BelaGest.servico;

/** Serviço inexistente ou pertencente a outra usuária (indistinguíveis para quem consulta). */
public class ServicoNaoEncontradoException extends RuntimeException {

    public ServicoNaoEncontradoException() {
        super("Serviço não encontrado.");
    }
}
