package com.belagest.BelaGest.agendamento;

public class TransicaoStatusInvalidaException extends RuntimeException {

    private final AgendamentoStatus de;
    private final AgendamentoStatus para;

    public TransicaoStatusInvalidaException(AgendamentoStatus de, AgendamentoStatus para) {
        super("Não é possível alterar o agendamento de " + de + " para " + para + ".");
        this.de = de;
        this.para = para;
    }

    public AgendamentoStatus getDe() {
        return de;
    }

    public AgendamentoStatus getPara() {
        return para;
    }
}
