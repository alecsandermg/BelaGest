package com.belagest.BelaGest.cliente;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.cliente.dto.ClienteAtualizacaoDTO;
import com.belagest.BelaGest.cliente.dto.ClienteCadastroDTO;
import com.belagest.BelaGest.cliente.dto.ClienteRespostaDTO;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/clientes")
public class ClienteController {

    private final ClienteService clienteService;

    public ClienteController(ClienteService clienteService) {
        this.clienteService = clienteService;
    }

    @PostMapping
    public ResponseEntity<ClienteRespostaDTO> cadastrar(
            @Valid @RequestBody ClienteCadastroDTO dados) {

        return ResponseEntity.status(HttpStatus.CREATED).body(clienteService.cadastrar(dados));
    }

    @GetMapping
    public ResponseEntity<List<ClienteRespostaDTO>> listar() {
        return ResponseEntity.ok(clienteService.listar());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ClienteRespostaDTO> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(clienteService.buscar(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ClienteRespostaDTO> atualizar(
            @PathVariable Long id,
            @Valid @RequestBody ClienteAtualizacaoDTO dados) {

        return ResponseEntity.ok(clienteService.atualizar(id, dados));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        clienteService.excluir(id);

        return ResponseEntity.noContent().build();
    }
}
