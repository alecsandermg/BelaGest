package com.belagest.BelaGest.anamnese;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.anamnese.dto.AnamneseCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseDetalheDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseResumoDTO;

import jakarta.validation.Valid;

/**
 * Fichas finalizadas são imutáveis: não há rotas de atualização nem de exclusão.
 * Este controller não registra logs, pois as respostas são dados de saúde.
 */
@RestController
@RequestMapping("/api/clientes/{clienteId}/anamneses")
public class AnamneseController {

    private final AnamneseService anamneseService;

    public AnamneseController(AnamneseService anamneseService) {
        this.anamneseService = anamneseService;
    }

    @PostMapping
    public ResponseEntity<AnamneseDetalheDTO> criar(
            @PathVariable Long clienteId,
            @Valid @RequestBody AnamneseCriacaoDTO dados) {

        return ResponseEntity.status(HttpStatus.CREATED).body(anamneseService.criar(clienteId, dados));
    }

    @GetMapping
    public ResponseEntity<List<AnamneseResumoDTO>> listar(@PathVariable Long clienteId) {
        return ResponseEntity.ok(anamneseService.listar(clienteId));
    }

    @GetMapping("/{versao}")
    public ResponseEntity<AnamneseDetalheDTO> buscarPorVersao(
            @PathVariable Long clienteId,
            @PathVariable Integer versao) {

        return ResponseEntity.ok(anamneseService.buscarPorVersao(clienteId, versao));
    }
}
