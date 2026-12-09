package com.belagest.BelaGest.cliente.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record ClienteRespostaDTO(
        Long id,
        String nome,
        String telefone,
        String email,
        LocalDate dataNascimento,
        String observacoes,
        LocalDateTime dataCriacao,
        LocalDateTime dataAtualizacao) {
}
