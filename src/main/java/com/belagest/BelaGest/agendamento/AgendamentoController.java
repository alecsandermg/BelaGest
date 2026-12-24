package com.belagest.BelaGest.agendamento;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.agendamento.dto.AgendamentoCancelamentoRequest;
import com.belagest.BelaGest.agendamento.dto.AgendamentoCancelamentoResponse;
import com.belagest.BelaGest.agendamento.dto.AgendamentoRequest;
import com.belagest.BelaGest.agendamento.dto.AgendamentoResponse;
import com.belagest.BelaGest.agendamento.dto.AgendamentoStatusRequest;
import com.belagest.BelaGest.agendamento.dto.EstornoCancelamentoRequest;
import com.belagest.BelaGest.agendamento.dto.ReceitaEstornavelResponse;
import com.belagest.BelaGest.shared.ChaveIdempotencia;

import jakarta.validation.Valid;

/**
 * Camada HTTP fina: converte DTOs e delega ao {@link AgendamentoService}, que obtém a
 * usuária autenticada por UsuarioAtual e aplica todas as regras de negócio.
 */
@RestController
@RequestMapping("/api/agendamentos")
public class AgendamentoController {

    private final AgendamentoService agendamentoService;

    public AgendamentoController(AgendamentoService agendamentoService) {
        this.agendamentoService = agendamentoService;
    }

    @PostMapping
    public ResponseEntity<AgendamentoResponse> criar(@Valid @RequestBody AgendamentoRequest dados) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(AgendamentoResponse.de(agendamentoService.criar(paraComando(dados))));
    }

    /**
     * Duas formas de consulta, as únicas suportadas pelo service: por período
     * ({@code inicio} inclusivo e {@code fim} exclusivo) ou por cliente ({@code clienteId}).
     */
    @GetMapping
    public ResponseEntity<List<AgendamentoResponse>> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime fim,
            @RequestParam(required = false) Long clienteId) {

        List<AgendamentoResultado> resultados;
        if (clienteId != null && inicio == null && fim == null) {
            resultados = agendamentoService.listarPorCliente(clienteId);
        }
        else if (clienteId == null && inicio != null && fim != null) {
            resultados = agendamentoService.listarPorPeriodo(inicio.toInstant(), fim.toInstant());
        }
        else {
            throw new AgendamentoInvalidoException(
                    "Informe o período (inicio e fim) ou a cliente (clienteId), mas não ambos.");
        }
        return ResponseEntity.ok(resultados.stream().map(AgendamentoResponse::de).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<AgendamentoResponse> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(AgendamentoResponse.de(agendamentoService.buscar(id)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AgendamentoResponse> atualizar(
            @PathVariable Long id,
            @Valid @RequestBody AgendamentoRequest dados) {

        return ResponseEntity.ok(AgendamentoResponse.de(agendamentoService.atualizar(id, paraComando(dados))));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<AgendamentoResponse> alterarStatus(
            @PathVariable Long id,
            @Valid @RequestBody AgendamentoStatusRequest dados,
            @RequestHeader(value = ChaveIdempotencia.CABECALHO, required = false) String chave) {

        AgendamentoStatus novo = dados.status();
        if (novo != AgendamentoStatus.CANCELADO && dados.motivo() != null && !dados.motivo().isBlank()) {
            throw new AgendamentoInvalidoException("O motivo só pode ser informado ao cancelar o agendamento.");
        }

        AgendamentoResultado resultado = switch (novo) {
            case CONFIRMADO -> agendamentoService.confirmar(id);
            case CONCLUIDO -> agendamentoService.concluir(id);
            case CANCELADO -> agendamentoService.cancelar(id, dados.motivo(),
                    ChaveIdempotencia.exigir(chave));
            // Nenhuma transição leva a AGENDADO; buscar() mantém o 404 para agendamento alheio
            case AGENDADO -> throw new TransicaoStatusInvalidaException(
                    agendamentoService.buscar(id).status(), AgendamentoStatus.AGENDADO);
        };
        return ResponseEntity.ok(AgendamentoResponse.de(resultado));
    }

    /** Receitas pagas do agendamento, com o já estornado e o restante estornável de cada uma. */
    @GetMapping("/{id}/receitas-estornaveis")
    public ResponseEntity<List<ReceitaEstornavelResponse>> receitasEstornaveis(@PathVariable Long id) {
        return ResponseEntity.ok(agendamentoService.receitasEstornaveis(id).stream()
                .map(ReceitaEstornavelResponse::de).toList());
    }

    /**
     * Cancelamento com os estornos da mesma operação, atômico e idempotente pela chave do
     * cabeçalho Idempotency-Key (obrigatório). O corpo é opcional.
     */
    @PostMapping("/{id}/cancelamento")
    public ResponseEntity<AgendamentoCancelamentoResponse> cancelar(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) AgendamentoCancelamentoRequest dados,
            @RequestHeader(value = ChaveIdempotencia.CABECALHO, required = false) String chave) {

        var chaveLida = ChaveIdempotencia.exigir(chave);
        String motivo = dados == null ? null : dados.motivo();
        var estornos = dados == null || dados.estornos() == null ? List.<EstornoCancelamentoRequest>of()
                : dados.estornos();
        AgendamentoCancelamentoResultado resultado = agendamentoService.cancelarComEstornos(id,
                new AgendamentoCancelamentoComando(motivo,
                        estornos.stream().map(EstornoCancelamentoRequest::paraSolicitacao).toList()),
                chaveLida);
        return ResponseEntity.ok(AgendamentoCancelamentoResponse.de(resultado));
    }

    private AgendamentoComando paraComando(AgendamentoRequest dados) {
        return new AgendamentoComando(
                dados.clienteId(),
                dados.dataHoraInicio().toInstant(),
                dados.servicoIds(),
                dados.observacoes());
    }
}
