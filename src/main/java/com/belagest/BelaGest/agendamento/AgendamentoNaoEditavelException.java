package com.belagest.BelaGest.agendamento;

/** Somente agendamentos AGENDADO ou CONFIRMADO podem ser editados. */
public class AgendamentoNaoEditavelException extends RuntimeException {

    public AgendamentoNaoEditavelException(AgendamentoStatus status) {
        super("Agendamentos com status " + status + " não podem ser editados.");
    }
}
