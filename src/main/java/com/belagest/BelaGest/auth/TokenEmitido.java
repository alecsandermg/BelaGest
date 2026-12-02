package com.belagest.BelaGest.auth;

import java.time.Instant;

public record TokenEmitido(String token, Instant expiraEm, long expiraEmSegundos) {

    @Override
    public String toString() {
        return "TokenEmitido[token=***, expiraEm=" + expiraEm + "]";
    }
}
