package com.belagest.BelaGest.servico;

import java.util.List;

/** A nova duração do serviço faria agendamentos existentes se sobreporem a outros. */
public class ServicoAlteracaoConflitanteException extends RuntimeException {

    private final List<Long> agendamentoIds;

    public ServicoAlteracaoConflitanteException(List<Long> agendamentoIds) {
        super("A nova duração do serviço causaria conflito de horário nos agendamentos: "
                + String.join(", ", agendamentoIds.stream().map(String::valueOf).toList()) + ".");
        this.agendamentoIds = List.copyOf(agendamentoIds);
    }

    public List<Long> getAgendamentoIds() {
        return agendamentoIds;
    }
}
