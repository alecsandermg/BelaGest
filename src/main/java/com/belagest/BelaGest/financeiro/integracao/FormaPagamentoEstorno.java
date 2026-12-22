package com.belagest.BelaGest.financeiro.integracao;

/**
 * Forma de pagamento nas operações de estorno, na linguagem do contrato. Os nomes coincidem
 * com os do financeiro, que faz a conversão.
 */
public enum FormaPagamentoEstorno {
    PIX,
    DINHEIRO,
    CARTAO_DEBITO,
    CARTAO_CREDITO,
    TRANSFERENCIA
}
