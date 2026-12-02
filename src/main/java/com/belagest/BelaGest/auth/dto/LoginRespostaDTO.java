package com.belagest.BelaGest.auth.dto;

public record LoginRespostaDTO(String accessToken, String tokenType, long expiresIn) {

    @Override
    public String toString() {
        return "LoginRespostaDTO[accessToken=***, tokenType=" + tokenType + "]";
    }
}
