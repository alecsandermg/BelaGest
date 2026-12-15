package com.belagest.BelaGest.agendamento;

/** Agendamento inexistente ou pertencente a outra usuária (indistinguíveis para quem consulta). */
public class AgendamentoNaoEncontradoException extends RuntimeException {

    public AgendamentoNaoEncontradoException() {
        super("Agendamento não encontrado.");
    }
}
