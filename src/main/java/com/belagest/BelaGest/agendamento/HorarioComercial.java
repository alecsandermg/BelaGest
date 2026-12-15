package com.belagest.BelaGest.agendamento;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Horário comercial de referência (08:00–22:00, todos os dias, em America/Sao_Paulo).
 * Serve apenas de aviso: nunca é motivo para rejeitar um agendamento.
 */
public final class HorarioComercial {

    public static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    public static final LocalTime ABERTURA = LocalTime.of(8, 0);
    public static final LocalTime FECHAMENTO = LocalTime.of(22, 0);

    private HorarioComercial() {
    }

    /** Verdadeiro se o início for antes das 08:00 ou se o término ultrapassar as 22:00 do dia de início. */
    public static boolean foraDoHorario(Instant inicio, Instant fim) {
        ZonedDateTime localInicio = inicio.atZone(FUSO);
        ZonedDateTime limite = localInicio.toLocalDate().atTime(FECHAMENTO).atZone(FUSO);
        return localInicio.toLocalTime().isBefore(ABERTURA) || !localInicio.isBefore(limite)
                || fim.isAfter(limite.toInstant());
    }
}
