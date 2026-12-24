package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;

/** O novo total do agendamento ficaria abaixo do valor líquido já recebido. */
public class AgendamentoTotalAbaixoDoRecebidoException extends RuntimeException {

    public AgendamentoTotalAbaixoDoRecebidoException(BigDecimal novoTotal, BigDecimal recebido) {
        super("O novo valor total do agendamento (R$ " + novoTotal.setScale(2, java.math.RoundingMode.HALF_UP)
                + ") não pode ser menor que o valor já recebido (R$ "
                + recebido.setScale(2, java.math.RoundingMode.HALF_UP) + ").");
    }
}
