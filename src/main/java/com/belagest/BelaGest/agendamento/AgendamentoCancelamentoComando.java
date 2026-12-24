package com.belagest.BelaGest.agendamento;

import java.util.List;

import com.belagest.BelaGest.financeiro.integracao.EstornoSolicitado;

/** Pedido de cancelamento: motivo opcional e os estornos que fazem parte da mesma operação. */
public record AgendamentoCancelamentoComando(String motivo, List<EstornoSolicitado> estornos) {

    public AgendamentoCancelamentoComando {
        estornos = estornos == null ? List.of() : List.copyOf(estornos);
    }
}
