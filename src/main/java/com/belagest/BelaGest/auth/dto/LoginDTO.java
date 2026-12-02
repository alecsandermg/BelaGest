package com.belagest.BelaGest.auth.dto;

import com.belagest.BelaGest.validation.MaxUtf8Bytes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginDTO(
        @NotBlank(message = "O e-mail é obrigatório")
        @Size(max = 150, message = "O e-mail deve ter no máximo 150 caracteres")
        String email,

        @NotBlank(message = "A senha é obrigatória")
        @MaxUtf8Bytes(value = 72, message = "A senha deve ter no máximo 72 bytes")
        String senha) {

    @Override
    public String toString() {
        return "LoginDTO[email=" + email + ", senha=***]";
    }
}
