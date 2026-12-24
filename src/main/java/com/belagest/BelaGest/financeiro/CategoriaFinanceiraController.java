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

import com.belagest.BelaGest.financeiro.dto.CategoriaAtivacaoRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaAtualizacaoRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaResponse;

import jakarta.validation.Valid;

/** Categorias não têm exclusão: só renomeação e ativação ou desativação. */
@RestController
@RequestMapping("/api/categorias-financeiras")
public class CategoriaFinanceiraController {

    private final CategoriaFinanceiraService categoriaService;

    public CategoriaFinanceiraController(CategoriaFinanceiraService categoriaService) {
        this.categoriaService = categoriaService;
    }

    @GetMapping
    public ResponseEntity<List<CategoriaResponse>> listar(
            @RequestParam(required = false) TipoCategoria tipo,
            @RequestParam(defaultValue = "false") boolean incluirInativas) {
        return ResponseEntity.ok(categoriaService.listar(tipo, incluirInativas));
    }

    @PostMapping
    public ResponseEntity<CategoriaResponse> criar(@Valid @RequestBody CategoriaRequest dados) {
        return ResponseEntity.status(HttpStatus.CREATED).body(categoriaService.criar(dados));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CategoriaResponse> renomear(
            @PathVariable Long id,
            @Valid @RequestBody CategoriaAtualizacaoRequest dados) {
        return ResponseEntity.ok(categoriaService.renomear(id, dados));
    }

    @PatchMapping("/{id}/ativacao")
    public ResponseEntity<CategoriaResponse> alterarAtivacao(
            @PathVariable Long id,
            @Valid @RequestBody CategoriaAtivacaoRequest dados) {
        return ResponseEntity.ok(categoriaService.alterarAtivacao(id, dados.ativa()));
    }
}
