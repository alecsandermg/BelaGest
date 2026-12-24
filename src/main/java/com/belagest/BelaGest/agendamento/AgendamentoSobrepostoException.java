package com.belagest.BelaGest.agendamento;

/** O intervalo solicitado conflita com outro agendamento AGENDADO ou CONFIRMADO. */
public class AgendamentoSobrepostoException extends RuntimeException {

    public AgendamentoSobrepostoException() {
        super("O horário informado conflita com outro agendamento.");
    }
}
