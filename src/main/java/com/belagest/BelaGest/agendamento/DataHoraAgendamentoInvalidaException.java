package com.belagest.BelaGest.agendamento;

/** Data/hora de início ausente, no passado ou fora do intervalo suportado. */
public class DataHoraAgendamentoInvalidaException extends RuntimeException {

    public DataHoraAgendamentoInvalidaException(String mensagem) {
        super(mensagem);
    }
}
