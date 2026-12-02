package com.belagest.BelaGest.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.belagest.BelaGest.usuario.EmailNormalizador;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    public AuthService(AuthenticationManager authenticationManager, JwtService jwtService) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
    }

    public TokenEmitido login(String email, String senha) {
        Authentication autenticacao;

        try {
            autenticacao = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(
                            EmailNormalizador.normalizar(email), senha));
        }
        catch (BadCredentialsException | UsernameNotFoundException | AccountStatusException ex) {
            // Mesma resposta para e-mail inexistente e senha incorreta
            throw new CredenciaisInvalidasException();
        }
        catch (AuthenticationException ex) {
            // Falha interna (ex.: InternalAuthenticationServiceException com o banco fora do ar).
            // Só a classe da causa é registrada: a mensagem pode conter o e-mail ou dados do banco.
            log.error("Falha interna ao autenticar: {} (causa raiz: {})",
                    ex.getClass().getSimpleName(), causaRaiz(ex).getClass().getName());
            throw new FalhaAutenticacaoException();
        }

        UsuarioAutenticado usuario = (UsuarioAutenticado) autenticacao.getPrincipal();
        return jwtService.emitirAccessToken(usuario.id());
    }

    private static Throwable causaRaiz(Throwable ex) {
        Throwable atual = ex;
        while (atual.getCause() != null && atual.getCause() != atual) {
            atual = atual.getCause();
        }
        return atual;
    }
}
