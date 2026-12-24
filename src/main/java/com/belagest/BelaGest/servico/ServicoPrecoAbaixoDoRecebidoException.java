package com.belagest.BelaGest.servico;

import java.util.List;

/** O novo preço do serviço deixaria agendamentos com total abaixo do valor líquido já recebido. */
public class ServicoPrecoAbaixoDoRecebidoException extends RuntimeException {

    private final List<Long> agendamentoIds;

    public ServicoPrecoAbaixoDoRecebidoException(List<Long> agendamentoIds) {
        super("O novo preço do serviço deixaria o total abaixo do valor já recebido nos agendamentos: "
                + String.join(", ", agendamentoIds.stream().map(String::valueOf).toList()) + ".");
        this.agendamentoIds = List.copyOf(agendamentoIds);
    }

    public List<Long> getAgendamentoIds() {
        return agendamentoIds;
    }
}
