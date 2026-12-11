package com.belagest.BelaGest.servico;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.servico.dto.ServicoAtivacaoRequest;
import com.belagest.BelaGest.servico.dto.ServicoRequest;
import com.belagest.BelaGest.servico.dto.ServicoResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/servicos")
public class ServicoController {

    private final ServicoService servicoService;

    public ServicoController(ServicoService servicoService) {
        this.servicoService = servicoService;
    }

    @GetMapping
    public ResponseEntity<List<ServicoResponse>> listar(
            @RequestParam(defaultValue = "false") boolean incluirInativos) {
        return ResponseEntity.ok(servicoService.listar(incluirInativos));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ServicoResponse> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(servicoService.buscarPorId(id));
    }

    @PostMapping
    public ResponseEntity<ServicoResponse> criar(@Valid @RequestBody ServicoRequest dados) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicoService.criar(dados));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ServicoResponse> atualizar(
            @PathVariable Long id,
            @Valid @RequestBody ServicoRequest dados) {
        return ResponseEntity.ok(servicoService.atualizar(id, dados));
    }

    @PatchMapping("/{id}/ativacao")
    public ResponseEntity<ServicoResponse> alterarAtivacao(
            @PathVariable Long id,
            @Valid @RequestBody ServicoAtivacaoRequest dados) {
        return ResponseEntity.ok(servicoService.alterarAtivacao(id, dados.ativo()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> desativar(@PathVariable Long id) {
        servicoService.desativar(id);
        return ResponseEntity.noContent().build();
    }
}
