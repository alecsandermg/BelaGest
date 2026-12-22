package com.belagest.BelaGest.agendamento.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/**
 * Cancelamento com os estornos da mesma operação. O corpo é opcional: sem estornos, o
 * agendamento só pode ser cancelado se nada líquido tiver sido recebido. A proprietária vem do JWT.
 */
public record AgendamentoCancelamentoRequest(
        @Size(max = 500, message = "O motivo deve ter no máximo 500 caracteres")
        String motivo,

        @Size(max = 50, message = "Informe no máximo 50 estornos por cancelamento")
        List<@Valid EstornoCancelamentoRequest> estornos) {
}
