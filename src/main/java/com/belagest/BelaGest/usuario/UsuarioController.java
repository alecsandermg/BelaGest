
package com.belagest.BelaGest.usuario;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;

import com.belagest.BelaGest.usuario.dto.UsuarioCadastroDTO;
import com.belagest.BelaGest.usuario.dto.UsuarioRespostaDTO;

@RestController
@RequestMapping("/api/usuarios")
public class UsuarioController {

    private final UsuarioService usuarioService;

    public UsuarioController(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;
    }

    @PostMapping
    public ResponseEntity<UsuarioRespostaDTO> cadastrar(
            @Valid @RequestBody UsuarioCadastroDTO dados) {

        Usuario usuario = usuarioService.cadastrarUsuario(
                dados.getNome(),
                dados.getEmail(),
                dados.getSenha(),
                dados.getTelefone(),
                dados.getNomeNegocio()
        );

        UsuarioRespostaDTO resposta = new UsuarioRespostaDTO(
                usuario.getId(),
                usuario.getNome(),
                usuario.getEmail(),
                usuario.getTelefone(),
                usuario.getNomeNegocio(),
                usuario.getDataCriacao()
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(resposta);
    }
}
