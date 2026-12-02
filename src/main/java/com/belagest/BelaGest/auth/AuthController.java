package com.belagest.BelaGest.auth;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.auth.dto.LoginDTO;
import com.belagest.BelaGest.auth.dto.LoginRespostaDTO;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginRespostaDTO> login(@Valid @RequestBody LoginDTO dados) {
        TokenEmitido token = authService.login(dados.email(), dados.senha());

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new LoginRespostaDTO(token.token(), "Bearer", token.expiraEmSegundos()));
    }
}
