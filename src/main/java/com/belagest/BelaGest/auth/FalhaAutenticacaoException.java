package com.belagest.BelaGest.auth;

/**
 * Falha interna ao autenticar (por exemplo, banco indisponível). Não estende
 * AuthenticationException de propósito: assim segue o tratamento de erro 500
 * em vez de ser convertida em 401 pelo Spring Security.
 * A causa original não é anexada, pois sua mensagem pode conter dados da requisição.
 */
public class FalhaAutenticacaoException extends RuntimeException {

    public FalhaAutenticacaoException() {
        super("Falha interna ao autenticar.");
    }
}
