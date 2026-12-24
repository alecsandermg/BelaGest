package com.belagest.BelaGest.agendamento;

/** Dados do agendamento que violam as regras de negócio (lista de serviços vazia ou repetida, etc.). */
public class AgendamentoInvalidoException extends RuntimeException {

    public AgendamentoInvalidoException(String mensagem) {
        super(mensagem);
    }
}
