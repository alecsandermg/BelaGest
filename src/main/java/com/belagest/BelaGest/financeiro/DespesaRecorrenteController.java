package com.belagest.BelaGest.financeiro;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteRequest;
import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteResponse;

import jakarta.validation.Valid;

/** Despesas recorrentes não têm exclusão: são desativadas e o histórico gerado permanece. */
@RestController
@RequestMapping("/api/despesas-recorrentes")
public class DespesaRecorrenteController {

    private final DespesaRecorrenteService recorrenteService;

    public DespesaRecorrenteController(DespesaRecorrenteService recorrenteService) {
        this.recorrenteService = recorrenteService;
    }

    @PostMapping
    public ResponseEntity<DespesaRecorrenteResponse> criar(@Valid @RequestBody DespesaRecorrenteRequest dados) {
        return ResponseEntity.status(HttpStatus.CREATED).body(recorrenteService.criar(dados));
    }

    @GetMapping
    public ResponseEntity<List<DespesaRecorrenteResponse>> listar(@RequestParam(required = false) Boolean ativa) {
        return ResponseEntity.ok(recorrenteService.listar(ativa));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DespesaRecorrenteResponse> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(recorrenteService.buscar(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<DespesaRecorrenteResponse> atualizar(@PathVariable Long id,
            @Valid @RequestBody DespesaRecorrenteRequest dados) {
        return ResponseEntity.ok(recorrenteService.atualizar(id, dados));
    }

    @PatchMapping("/{id}/desativacao")
    public ResponseEntity<DespesaRecorrenteResponse> desativar(@PathVariable Long id) {
        return ResponseEntity.ok(recorrenteService.desativar(id));
    }
}
