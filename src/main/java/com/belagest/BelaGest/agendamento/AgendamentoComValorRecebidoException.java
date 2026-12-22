package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;

/** O cancelamento exige que todo o valor recebido seja estornado, e ainda resta saldo líquido recebido. */
public class AgendamentoComValorRecebidoException extends RuntimeException {

    public AgendamentoComValorRecebidoException(BigDecimal recebido) {
        super("Para cancelar o agendamento, todo o valor recebido deve ser estornado. Ainda restam R$ "
                + recebido.setScale(2, java.math.RoundingMode.HALF_UP) + " a estornar.");
    }
}
