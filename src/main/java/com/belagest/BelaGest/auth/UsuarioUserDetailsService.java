package com.belagest.BelaGest.auth;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.belagest.BelaGest.usuario.EmailNormalizador;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@Service
public class UsuarioUserDetailsService implements UserDetailsService {

    private final UsuarioRepository usuarioRepository;

    public UsuarioUserDetailsService(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return usuarioRepository.findByEmail(EmailNormalizador.normalizar(email))
                .map(usuario -> new UsuarioAutenticado(
                        usuario.getId(), usuario.getEmail(), usuario.getSenhaHash()))
                .orElseThrow(() -> new UsernameNotFoundException("Usuária não encontrada"));
    }
}
