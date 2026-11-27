
package com.belagest.BelaGest.usuario;

import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UsuarioService {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;

    public UsuarioService(
            UsuarioRepository usuarioRepository,
            PasswordEncoder passwordEncoder) {

        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Usuario cadastrarUsuario(
            String nome,
            String email,
            String senha,
            String telefone,
            String nomeNegocio) {

        String emailNormalizado = email.trim().toLowerCase(Locale.ROOT);

        if (usuarioRepository.existsByEmail(emailNormalizado)) {
        	throw new ResponseStatusException(
        		    HttpStatus.CONFLICT,
        		    "Este e-mail já está cadastrado."
        		);

        Usuario usuario = new Usuario();

        usuario.setNome(nome);
        usuario.setEmail(emailNormalizado);
        usuario.setSenhaHash(passwordEncoder.encode(senha));
        usuario.setTelefone(telefone);
        usuario.setNomeNegocio(nomeNegocio);

        return usuarioRepository.save(usuario);
    }
}
