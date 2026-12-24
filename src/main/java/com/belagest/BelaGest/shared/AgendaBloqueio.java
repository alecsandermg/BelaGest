package com.belagest.BelaGest.shared;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

/**
 * Serializa todas as operações de agenda e financeiras de uma mesma usuária com um lock de linha
 * (SELECT ... FOR UPDATE) na linha dela em usuario. É sempre o primeiro lock adquirido
 * por qualquer operação que altera agendamentos, serviços, disponibilidade ou valores recebidos,
 * o que mantém uma ordem única de aquisição e evita deadlocks.
 */
@Component
public class AgendaBloqueio {

    private final UsuarioRepository usuarioRepository;

    public AgendaBloqueio(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    // O lock só vale dentro de uma transação: sem ela seria liberado antes da checagem
    @Transactional(propagation = Propagation.MANDATORY)
    public Usuario bloquear(Long usuarioId) {
        return usuarioRepository.findComBloqueioById(usuarioId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Usuária não autenticada"));
    }
}
