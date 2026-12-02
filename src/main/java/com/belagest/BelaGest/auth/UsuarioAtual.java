package com.belagest.BelaGest.auth;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Fornece o id da usuária autenticada, obtido exclusivamente do JWT validado.
 * Os services devem usar este id (nunca um usuarioId enviado pelo frontend).
 */
@Component
public class UsuarioAtual {

    public Long id() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();

        if (!(autenticacao instanceof JwtAuthenticationToken jwtAutenticado)
                || !jwtAutenticado.isAuthenticated()) {
            throw new AuthenticationCredentialsNotFoundException("Usuária não autenticada");
        }

        try {
            return Long.valueOf(jwtAutenticado.getToken().getSubject());
        }
        catch (NumberFormatException ex) {
            throw new AuthenticationCredentialsNotFoundException("Usuária não autenticada");
        }
    }
}
