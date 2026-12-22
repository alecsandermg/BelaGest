package com.belagest.BelaGest.financeiro.dto;

import java.util.List;

/** Página de resultados; {@code pagina} começa em zero. */
public record PaginaResponse<T>(
        List<T> conteudo,
        int pagina,
        int tamanho,
        long totalElementos,
        int totalPaginas) {
}
