package com.belagest.BelaGest.usuario;

import java.util.Locale;

/** Normalização única do e-mail, usada no cadastro e no login. */
public final class EmailNormalizador {

    private EmailNormalizador() {
    }

    public static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
