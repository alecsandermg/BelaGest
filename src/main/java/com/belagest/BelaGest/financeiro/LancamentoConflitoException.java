package com.belagest.BelaGest.financeiro;

/**
 * Conflito com o estado atual: lançamento não pendente, saldo do agendamento excedido,
 * agendamento cancelado ou chave de idempotência reutilizada com outra requisição (HTTP 409).
 */
public class LancamentoConflitoException extends RuntimeException {

    public LancamentoConflitoException(String mensagem) {
        super(mensagem);
    }
}
