package com.belagest.BelaGest.financeiro;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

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

import com.belagest.BelaGest.financeiro.dto.CancelamentoRequest;
import com.belagest.BelaGest.financeiro.dto.CorrecaoRequest;
import com.belagest.BelaGest.financeiro.dto.EstornoRequest;
import com.belagest.BelaGest.financeiro.dto.HistoricoResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoEdicaoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PagamentoRequest;
import com.belagest.BelaGest.financeiro.dto.PaginaResponse;
import com.belagest.BelaGest.financeiro.dto.RelatorioCategoriasResponse;
import com.belagest.BelaGest.financeiro.dto.ResumoFinanceiroResponse;

import com.belagest.BelaGest.shared.ChaveIdempotencia;

import jakarta.validation.Valid;

/**
 * Lançamentos não têm exclusão: pendentes são cancelados e o histórico só cresce. Estornos e
 * correções são imutáveis. O cabeçalho Idempotency-Key (UUID) é obrigatório em tudo que registra
 * pagamento: criação como PAGO, pagamento, estorno e correção de estorno.
 */
@RestController
@RequestMapping("/api/lancamentos")
public class LancamentoFinanceiroController {

    private static final String CABECALHO_IDEMPOTENCIA = ChaveIdempotencia.CABECALHO;

    private final LancamentoFinanceiroService lancamentoService;
    private final EstornoService estornoService;
    private final RelatorioFinanceiroService relatorioService;

    public LancamentoFinanceiroController(LancamentoFinanceiroService lancamentoService,
            EstornoService estornoService, RelatorioFinanceiroService relatorioService) {
        this.lancamentoService = lancamentoService;
        this.estornoService = estornoService;
        this.relatorioService = relatorioService;
    }

    @PostMapping
    public ResponseEntity<LancamentoResponse> criar(
            @Valid @RequestBody LancamentoRequest dados,
            @RequestHeader(value = CABECALHO_IDEMPOTENCIA, required = false) String chave) {
        // Repetição idempotente devolve o mesmo resultado (e status) da requisição original
        // Só lançamentos criados como PAGO exigem a chave; o service recusa a ausência nesse caso
        UUID chaveLida = chave == null || chave.isBlank() ? null : ChaveIdempotencia.exigir(chave);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(lancamentoService.criar(dados, chaveLida).lancamento());
    }

    @GetMapping
    public ResponseEntity<PaginaResponse<LancamentoResponse>> listar(
            @RequestParam(required = false) TipoLancamento tipo,
            @RequestParam(required = false) StatusLancamento status,
            @RequestParam(required = false) Long categoriaId,
            @RequestParam(required = false) Long clienteId,
            @RequestParam(required = false) Long agendamentoId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate vencimentoInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate vencimentoFim,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate pagamentoInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate pagamentoFim,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "" + LancamentoFinanceiroService.TAMANHO_PADRAO_PAGINA) int tamanho,
            @RequestParam(required = false) String ordenarPor,
            @RequestParam(required = false) String direcao) {
        LancamentoFiltro filtro = new LancamentoFiltro(tipo, status, categoriaId, clienteId, agendamentoId,
                vencimentoInicio, vencimentoFim, pagamentoInicio, pagamentoFim);
        return ResponseEntity.ok(lancamentoService.listar(filtro, pagina, tamanho, ordenarPor, direcao));
    }

    /** Resumo do período (padrão: mês corrente em America/Sao_Paulo; máximo de 366 dias). */
    @GetMapping("/resumo")
    public ResponseEntity<ResumoFinanceiroResponse> resumo(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim) {
        return ResponseEntity.ok(relatorioService.resumo(inicio, fim));
    }

    @GetMapping("/relatorio/categorias")
    public ResponseEntity<RelatorioCategoriasResponse> categorias(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim) {
        return ResponseEntity.ok(relatorioService.categorias(inicio, fim));
    }

    /** Receitas pendentes, filtráveis por situação de vencimento (VENCIDO, HOJE, FUTURO). */
    @GetMapping("/a-receber")
    public ResponseEntity<PaginaResponse<LancamentoResponse>> aReceber(
            @RequestParam(required = false) RelatorioFinanceiroService.Vencimento vencimento,
            @RequestParam(required = false) Long categoriaId,
            @RequestParam(required = false) Long clienteId,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "" + LancamentoFinanceiroService.TAMANHO_PADRAO_PAGINA) int tamanho,
            @RequestParam(required = false) String ordenarPor,
            @RequestParam(required = false) String direcao) {
        return ResponseEntity.ok(relatorioService.pendentes(TipoLancamento.RECEITA, vencimento, categoriaId,
                clienteId, pagina, tamanho, ordenarPor, direcao));
    }

    /** Despesas pendentes, filtráveis por situação de vencimento (VENCIDO, HOJE, FUTURO). */
    @GetMapping("/a-pagar")
    public ResponseEntity<PaginaResponse<LancamentoResponse>> aPagar(
            @RequestParam(required = false) RelatorioFinanceiroService.Vencimento vencimento,
            @RequestParam(required = false) Long categoriaId,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "" + LancamentoFinanceiroService.TAMANHO_PADRAO_PAGINA) int tamanho,
            @RequestParam(required = false) String ordenarPor,
            @RequestParam(required = false) String direcao) {
        return ResponseEntity.ok(relatorioService.pendentes(TipoLancamento.DESPESA, vencimento, categoriaId,
                null, pagina, tamanho, ordenarPor, direcao));
    }

    @GetMapping("/{id}")
    public ResponseEntity<LancamentoResponse> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(lancamentoService.buscar(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<LancamentoResponse> editar(
            @PathVariable Long id,
            @Valid @RequestBody LancamentoEdicaoRequest dados) {
        return ResponseEntity.ok(lancamentoService.editar(id, dados));
    }

    @PatchMapping("/{id}/pagamento")
    public ResponseEntity<LancamentoResponse> pagar(
            @PathVariable Long id,
            @Valid @RequestBody PagamentoRequest dados,
            @RequestHeader(value = CABECALHO_IDEMPOTENCIA, required = false) String chave) {
        return ResponseEntity.ok(lancamentoService.pagar(id, dados, ChaveIdempotencia.exigir(chave)).lancamento());
    }

    @PatchMapping("/{id}/cancelamento")
    public ResponseEntity<LancamentoResponse> cancelar(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CancelamentoRequest dados) {
        return ResponseEntity.ok(lancamentoService.cancelar(id, dados));
    }

    /** Estorno total ou parcial da receita paga {@code id}. */
    @PostMapping("/{id}/estornos")
    public ResponseEntity<LancamentoResponse> estornar(
            @PathVariable Long id,
            @Valid @RequestBody EstornoRequest dados,
            @RequestHeader(value = CABECALHO_IDEMPOTENCIA, required = false) String chave) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(estornoService.estornar(id, dados, ChaveIdempotencia.exigir(chave)).lancamento());
    }

    /** Correção do estorno {@code id}: cria uma receita compensatória paga. */
    @PostMapping("/{id}/correcao")
    public ResponseEntity<LancamentoResponse> corrigirEstorno(
            @PathVariable Long id,
            @Valid @RequestBody CorrecaoRequest dados,
            @RequestHeader(value = CABECALHO_IDEMPOTENCIA, required = false) String chave) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(estornoService.corrigir(id, dados, ChaveIdempotencia.exigir(chave)).lancamento());
    }

    @GetMapping("/{id}/historico")
    public ResponseEntity<List<HistoricoResponse>> historico(@PathVariable Long id) {
        return ResponseEntity.ok(lancamentoService.historico(id));
    }
}
