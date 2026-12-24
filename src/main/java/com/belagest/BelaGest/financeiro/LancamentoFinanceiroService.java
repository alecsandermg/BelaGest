package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.financeiro.dto.CancelamentoRequest;
import com.belagest.BelaGest.financeiro.dto.HistoricoResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoEdicaoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PagamentoRequest;
import com.belagest.BelaGest.financeiro.dto.PaginaResponse;
import com.belagest.BelaGest.financeiro.integracao.ConsultaAgendamento;
import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;
import com.belagest.BelaGest.financeiro.integracao.ResumoAgendamento;
import com.belagest.BelaGest.financeiro.integracao.SituacaoAgendamento;
import com.belagest.BelaGest.shared.AgendaBloqueio;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lançamentos financeiros (receitas e despesas) da usuária autenticada.
 *
 * <p>Protocolo das operações que escrevem: (1) lock da usuária, (2) releitura dos dados depois
 * dele, (3) validações, (4) escrita condicional e histórico na mesma transação. O dono vem
 * sempre de {@link UsuarioAtual}. Mudanças de estado são UPDATEs condicionais ao status
 * PENDENTE, com conferência das linhas afetadas.
 *
 * <p>Idempotência: a chave do cabeçalho Idempotency-Key é obrigatória em toda operação que cria
 * dinheiro pago (criação como PAGO e pagamento de pendente) e fica em chave_idempotencia do
 * próprio lançamento pago. Uma repetição idêntica devolve o resultado original; a mesma chave com outra
 * requisição é conflito. A comparação é feita contra os campos já gravados, que são imutáveis
 * depois de PAGO.
 */
@Service
public class LancamentoFinanceiroService {

    static final int TAMANHO_MAXIMO_PAGINA = 100;
    static final int TAMANHO_PADRAO_PAGINA = 20;

    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");
    private static final String ORIGEM_USUARIO = "USUARIO";
    private static final String CHAVE_UNICA = "uk_lancamento_idempotencia";

    /** Resultado de uma operação idempotente; {@code repetida} indica que nada novo foi gravado. */
    public record Resultado(LancamentoResponse lancamento, boolean repetida) {
    }

    private final LancamentoFinanceiroRepository lancamentoRepository;
    private final CategoriaFinanceiraRepository categoriaRepository;
    private final LancamentoConsultas consultas;
    private final ConsultaAgendamento agendamentos;
    private final RecebimentosAgendamento recebimentos;
    private final AgendaBloqueio agendaBloqueio;
    private final UsuarioAtual usuarioAtual;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public LancamentoFinanceiroService(
            LancamentoFinanceiroRepository lancamentoRepository,
            CategoriaFinanceiraRepository categoriaRepository,
            LancamentoConsultas consultas,
            ConsultaAgendamento agendamentos,
            RecebimentosAgendamento recebimentos,
            AgendaBloqueio agendaBloqueio,
            UsuarioAtual usuarioAtual,
            Clock clock,
            JsonMapper jsonMapper) {
        this.lancamentoRepository = lancamentoRepository;
        this.categoriaRepository = categoriaRepository;
        this.consultas = consultas;
        this.agendamentos = agendamentos;
        this.recebimentos = recebimentos;
        this.agendaBloqueio = agendaBloqueio;
        this.usuarioAtual = usuarioAtual;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    // ---------- Consultas ----------

    @Transactional(readOnly = true)
    public PaginaResponse<LancamentoResponse> listar(LancamentoFiltro filtro, int pagina, int tamanho) {
        return listar(filtro, pagina, tamanho, null, null);
    }

    /**
     * Listagem paginada. {@code ordenarPor} só aceita os campos da lista branca ORDENAVEIS (nunca
     * vai cru para o SQL); sem ele, a ordem padrão é a data de pagamento ou vencimento, a mais
     * recente primeiro.
     */
    @Transactional(readOnly = true)
    public PaginaResponse<LancamentoResponse> listar(LancamentoFiltro filtro, int pagina, int tamanho,
            String ordenarPor, String direcao) {
        if (pagina < 0) {
            throw new LancamentoInvalidoException("A página deve ser maior ou igual a zero.");
        }
        if (tamanho < 1 || tamanho > TAMANHO_MAXIMO_PAGINA) {
            throw new LancamentoInvalidoException(
                    "O tamanho da página deve estar entre 1 e " + TAMANHO_MAXIMO_PAGINA + ".");
        }
        validarIntervalo(filtro.vencimentoInicio(), filtro.vencimentoFim(), "vencimento");
        validarIntervalo(filtro.pagamentoInicio(), filtro.pagamentoFim(), "pagamento");

        Long usuarioId = usuarioAtual.id();
        LancamentoConsultas.Pagina resultado =
                consultas.listar(usuarioId, filtro, pagina, tamanho, ordem(ordenarPor, direcao));
        Map<Long, LancamentoConsultas.Detalhe> detalhes = consultas.detalhes(usuarioId,
                resultado.itens().stream().map(LancamentoFinanceiro::getId).toList());
        List<LancamentoResponse> conteudo = resultado.itens().stream()
                .map(l -> paraResposta(l, detalhes.get(l.getId()))).toList();
        int totalPaginas = (int) ((resultado.total() + tamanho - 1) / tamanho);
        return new PaginaResponse<>(conteudo, pagina, tamanho, resultado.total(), totalPaginas);
    }

    // Campo da API -> coluna; é a lista branca de ordenação
    private static final Map<String, String> ORDENAVEIS = Map.of(
            "id", "l.id",
            "valor", "l.valor",
            "dataVencimento", "l.data_vencimento",
            "dataPagamento", "l.data_pagamento",
            "dataCriacao", "l.data_criacao");

    private static String ordem(String ordenarPor, String direcao) {
        if (ordenarPor == null || ordenarPor.isBlank()) {
            if (direcao != null && !direcao.isBlank()) {
                throw new LancamentoInvalidoException("Informe o campo de ordenação junto com a direção.");
            }
            return "coalesce(l.data_pagamento, l.data_vencimento) DESC, l.id DESC";
        }
        String coluna = ORDENAVEIS.get(ordenarPor);
        if (coluna == null) {
            throw new LancamentoInvalidoException("Campo de ordenação inválido. Use um de: "
                    + String.join(", ", new java.util.TreeSet<>(ORDENAVEIS.keySet())) + ".");
        }
        String sentido;
        if (direcao == null || direcao.isBlank() || direcao.equalsIgnoreCase("asc")) {
            sentido = "ASC";
        }
        else if (direcao.equalsIgnoreCase("desc")) {
            sentido = "DESC";
        }
        else {
            throw new LancamentoInvalidoException("A direção deve ser asc ou desc.");
        }
        return coluna + " " + sentido + " NULLS LAST, l.id " + sentido;
    }

    @Transactional(readOnly = true)
    public LancamentoResponse buscar(Long id) {
        return montar(buscarDaUsuaria(id, usuarioAtual.id()));
    }

    @Transactional(readOnly = true)
    public List<HistoricoResponse> historico(Long id) {
        Long usuarioId = usuarioAtual.id();
        buscarDaUsuaria(id, usuarioId);
        return consultas.historico(usuarioId, id).stream().map(this::paraHistorico).toList();
    }

    // ---------- Criação ----------

    @Transactional
    public Resultado criar(LancamentoRequest request, UUID chave) {
        Long usuarioId = usuarioAtual.id();
        StatusLancamento status = request.status() == null ? StatusLancamento.PENDENTE : request.status();
        validarFormaDaRequisicao(request, status);
        boolean pago = status == StatusLancamento.PAGO;
        if (pago) {
            exigirChave(chave);
        }

        agendaBloqueio.bloquear(usuarioId);

        Dados dados = Dados.de(request);
        // A repetição precisa ser reconhecida antes de qualquer validação que dependa do estado
        // atual (saldo, categoria), que já reflete o próprio pagamento original
        if (pago) {
            Optional<LancamentoFinanceiro> existente =
                    lancamentoRepository.findByUsuarioIdAndChaveIdempotencia(usuarioId, chave);
            if (existente.isPresent()) {
                if (corresponde(existente.get(), dados)) {
                    return new Resultado(montar(existente.get()), true);
                }
                throw chaveReutilizada();
            }
        }

        validarDataDePagamento(dados.dataPagamento(), pago);
        CategoriaFinanceira categoria = categoriaValida(usuarioId, dados.categoriaId(), dados.tipo());

        if (dados.agendamentoId() != null) {
            ResumoAgendamento agendamento = agendamentoDaUsuaria(usuarioId, dados.agendamentoId());
            exigirAgendamentoNaoCancelado(agendamento);
            if (pago) {
                validarSaldo(usuarioId, agendamento, dados.valor());
            }
        }
        else if (dados.clienteId() != null) {
            exigirClienteDaUsuaria(usuarioId, dados.clienteId());
        }

        LancamentoFinanceiro lancamento = new LancamentoFinanceiro();
        lancamento.setUsuarioId(usuarioId);
        lancamento.setTipo(dados.tipo());
        lancamento.setStatus(status);
        lancamento.setCategoriaId(categoria.getId());
        lancamento.setAgendamentoId(dados.agendamentoId());
        lancamento.setClienteId(dados.clienteId());
        lancamento.setDescricao(dados.descricao());
        lancamento.setValor(dados.valor());
        lancamento.setDataVencimento(dados.dataVencimento());
        lancamento.setObservacoes(dados.observacoes());
        if (pago) {
            lancamento.setDataPagamento(dados.dataPagamento());
            lancamento.setFormaPagamento(dados.formaPagamento());
            lancamento.setChaveIdempotencia(chave);
        }
        LancamentoFinanceiro salvo = gravarNovo(lancamento);

        consultas.registrarEvento(usuarioId, salvo.getId(), "CRIACAO", null, status, null, null,
                ORIGEM_USUARIO, agora());
        return new Resultado(montar(salvo), false);
    }

    // ---------- Edição de pendentes ----------

    @Transactional
    public LancamentoResponse editar(Long id, LancamentoEdicaoRequest request) {
        Long usuarioId = usuarioAtual.id();
        agendaBloqueio.bloquear(usuarioId);
        LancamentoFinanceiro atual = buscarDaUsuaria(id, usuarioId);

        if (request.tipo() != null && request.tipo() != atual.getTipo()) {
            throw new LancamentoInvalidoException("O tipo do lançamento não pode ser alterado.");
        }
        if (request.agendamentoId() != null && !request.agendamentoId().equals(atual.getAgendamentoId())) {
            throw new LancamentoInvalidoException("O agendamento do lançamento não pode ser alterado.");
        }
        exigirPendente(atual);

        String descricao = request.descricao().trim();
        String observacoes = texto(request.observacoes());
        BigDecimal valor = request.valor().setScale(2);
        Long clienteId = request.clienteId();
        if (clienteId != null) {
            if (atual.getTipo() != TipoLancamento.RECEITA || atual.getAgendamentoId() != null) {
                throw new LancamentoInvalidoException(
                        "O cliente só pode ser informado em receitas sem agendamento.");
            }
            exigirClienteDaUsuaria(usuarioId, clienteId);
        }
        CategoriaFinanceira categoria = categoriaValida(usuarioId, request.categoriaId(), atual.getTipo());

        Map<String, Object> alteracoes = new LinkedHashMap<>();
        registrarSeMudou(alteracoes, "descricao", atual.getDescricao(), descricao);
        if (atual.getValor().compareTo(valor) != 0) {
            alteracoes.put("valor", de(atual.getValor().toPlainString(), valor.toPlainString()));
        }
        registrarSeMudou(alteracoes, "dataVencimento", paraTexto(atual.getDataVencimento()),
                paraTexto(request.dataVencimento()));
        registrarSeMudou(alteracoes, "categoriaId", atual.getCategoriaId(), categoria.getId());
        registrarSeMudou(alteracoes, "observacoes", atual.getObservacoes(), observacoes);
        registrarSeMudou(alteracoes, "clienteId", atual.getClienteId(), clienteId);
        if (alteracoes.isEmpty()) {
            return montar(atual);
        }

        Instant agora = agora();
        int linhas = lancamentoRepository.editar(id, usuarioId, StatusLancamento.PENDENTE, descricao, valor,
                request.dataVencimento(), categoria.getId(), observacoes, clienteId, agora);
        if (linhas != 1) {
            throw estadoAlterado();
        }
        consultas.registrarEvento(usuarioId, id, "EDICAO", StatusLancamento.PENDENTE, StatusLancamento.PENDENTE,
                json(alteracoes), null, ORIGEM_USUARIO, agora);
        return montar(buscarDaUsuaria(id, usuarioId));
    }

    // ---------- Pagamento ----------

    @Transactional
    public Resultado pagar(Long id, PagamentoRequest request, UUID chave) {
        Long usuarioId = usuarioAtual.id();
        exigirChave(chave);
        agendaBloqueio.bloquear(usuarioId);

        Optional<LancamentoFinanceiro> existente =
                lancamentoRepository.findByUsuarioIdAndChaveIdempotencia(usuarioId, chave);
        if (existente.isPresent()) {
            LancamentoFinanceiro l = existente.get();
            // Estornos e correções também carregam chave, mas nunca são o resultado de um pagamento
            boolean mesmoPagamento = l.getId().equals(id) && l.getStatus() == StatusLancamento.PAGO
                    && l.getTipo() != TipoLancamento.ESTORNO && l.getCorrigeId() == null
                    && Objects.equals(l.getDataPagamento(), request.dataPagamento())
                    && l.getFormaPagamento() == request.formaPagamento();
            if (mesmoPagamento) {
                return new Resultado(montar(l), true);
            }
            throw chaveReutilizada();
        }

        LancamentoFinanceiro atual = buscarDaUsuaria(id, usuarioId);
        exigirPendente(atual);
        validarDataDePagamento(request.dataPagamento(), true);

        if (atual.getAgendamentoId() != null) {
            ResumoAgendamento agendamento = agendamentoDaUsuaria(usuarioId, atual.getAgendamentoId());
            exigirAgendamentoNaoCancelado(agendamento);
            validarSaldo(usuarioId, agendamento, atual.getValor());
        }

        Instant agora = agora();
        int linhas = lancamentoRepository.pagar(id, usuarioId, StatusLancamento.PAGO, StatusLancamento.PENDENTE,
                request.dataPagamento(), request.formaPagamento(), chave, agora);
        if (linhas != 1) {
            throw estadoAlterado();
        }
        consultas.registrarEvento(usuarioId, id, "TRANSICAO_STATUS", StatusLancamento.PENDENTE,
                StatusLancamento.PAGO, null, null, ORIGEM_USUARIO, agora);
        return new Resultado(montar(buscarDaUsuaria(id, usuarioId)), false);
    }

    // ---------- Cancelamento ----------

    @Transactional
    public LancamentoResponse cancelar(Long id, CancelamentoRequest request) {
        Long usuarioId = usuarioAtual.id();
        agendaBloqueio.bloquear(usuarioId);
        LancamentoFinanceiro atual = buscarDaUsuaria(id, usuarioId);
        exigirPendente(atual);

        String motivo = request == null ? null : texto(request.motivo());
        Instant agora = agora();
        int linhas = lancamentoRepository.cancelar(id, usuarioId, StatusLancamento.CANCELADO,
                StatusLancamento.PENDENTE, motivo, agora);
        if (linhas != 1) {
            throw estadoAlterado();
        }
        consultas.registrarEvento(usuarioId, id, "TRANSICAO_STATUS", StatusLancamento.PENDENTE,
                StatusLancamento.CANCELADO, null, motivo, ORIGEM_USUARIO, agora);
        return montar(buscarDaUsuaria(id, usuarioId));
    }

    // ---------- Validações ----------

    private record Dados(TipoLancamento tipo, Long categoriaId, String descricao, BigDecimal valor,
            LocalDate dataVencimento, LocalDate dataPagamento, FormaPagamento formaPagamento,
            String observacoes, Long agendamentoId, Long clienteId) {

        static Dados de(LancamentoRequest r) {
            return new Dados(r.tipo(), r.categoriaId(), r.descricao().trim(), r.valor().setScale(2),
                    r.dataVencimento(), r.dataPagamento(), r.formaPagamento(), texto(r.observacoes()),
                    r.agendamentoId(), r.clienteId());
        }
    }

    // Regras que dependem só da requisição: rodam antes de qualquer acesso ao banco
    private void validarFormaDaRequisicao(LancamentoRequest r, StatusLancamento status) {
        if (r.tipo() == TipoLancamento.ESTORNO) {
            throw new LancamentoInvalidoException("Estornos não podem ser criados por este recurso.");
        }
        if (status == StatusLancamento.CANCELADO) {
            throw new LancamentoInvalidoException("Um lançamento não pode ser criado como cancelado.");
        }
        if (status == StatusLancamento.PENDENTE) {
            if (r.dataVencimento() == null) {
                throw new LancamentoInvalidoException("A data de vencimento é obrigatória para lançamentos pendentes.");
            }
            if (r.dataPagamento() != null || r.formaPagamento() != null) {
                throw new LancamentoInvalidoException(
                        "Lançamentos pendentes não aceitam data nem forma de pagamento.");
            }
        }
        else if (r.dataPagamento() == null || r.formaPagamento() == null) {
            throw new LancamentoInvalidoException(
                    "A data e a forma de pagamento são obrigatórias para lançamentos pagos.");
        }
        if (r.tipo() == TipoLancamento.DESPESA && (r.agendamentoId() != null || r.clienteId() != null)) {
            throw new LancamentoInvalidoException("Despesas não podem ter agendamento nem cliente.");
        }
        if (r.agendamentoId() != null && r.clienteId() != null) {
            throw new LancamentoInvalidoException(
                    "Com agendamento, o cliente é o do agendamento e não deve ser informado.");
        }
    }

    private void validarDataDePagamento(LocalDate dataPagamento, boolean pago) {
        if (pago && dataPagamento.isAfter(hoje())) {
            throw new LancamentoInvalidoException("A data do pagamento não pode estar no futuro.");
        }
    }

    private void validarIntervalo(LocalDate inicio, LocalDate fim, String nome) {
        if (inicio != null && fim != null && inicio.isAfter(fim)) {
            throw new LancamentoInvalidoException("O intervalo de " + nome + " é inválido: início posterior ao fim.");
        }
    }

    private CategoriaFinanceira categoriaValida(Long usuarioId, Long categoriaId, TipoLancamento tipo) {
        CategoriaFinanceira categoria = categoriaRepository.findByIdAndUsuarioId(categoriaId, usuarioId)
                .orElseThrow(CategoriaNaoEncontradaException::new);
        if (!categoria.isAtiva()) {
            throw new LancamentoInvalidoException("A categoria está inativa.");
        }
        if (!categoria.getTipo().name().equals(tipo.name())) {
            throw new LancamentoInvalidoException("O tipo da categoria deve ser o mesmo do lançamento.");
        }
        return categoria;
    }

    private ResumoAgendamento agendamentoDaUsuaria(Long usuarioId, Long agendamentoId) {
        return agendamentos.resumir(usuarioId, agendamentoId)
                .orElseThrow(() -> new ReferenciaNaoEncontradaException("Agendamento não encontrado."));
    }

    private void exigirAgendamentoNaoCancelado(ResumoAgendamento agendamento) {
        if (agendamento.situacao() == SituacaoAgendamento.CANCELADO) {
            throw new LancamentoConflitoException("O agendamento está cancelado e não pode receber receitas.");
        }
    }

    // Saldo = total do agendamento - (receitas pagas - estornos pagos), relido sob o lock da usuária
    void validarSaldo(Long usuarioId, ResumoAgendamento agendamento, BigDecimal valor) {
        BigDecimal recebido = recebimentos.valorLiquidoRecebido(usuarioId, agendamento.id());
        BigDecimal restante = agendamento.total().subtract(recebido);
        if (valor.compareTo(restante) > 0) {
            throw new LancamentoConflitoException("O valor excede o saldo restante do agendamento (R$ "
                    + restante.max(BigDecimal.ZERO).setScale(2, java.math.RoundingMode.HALF_UP) + ").");
        }
    }

    private void exigirClienteDaUsuaria(Long usuarioId, Long clienteId) {
        if (lancamentoRepository.contarClienteDaUsuaria(clienteId, usuarioId) == 0) {
            throw new ReferenciaNaoEncontradaException("Cliente não encontrado.");
        }
    }

    private void exigirPendente(LancamentoFinanceiro lancamento) {
        if (lancamento.getStatus() != StatusLancamento.PENDENTE) {
            throw new LancamentoConflitoException(
                    "Somente lançamentos pendentes podem ser alterados (status atual: "
                            + lancamento.getStatus() + ").");
        }
    }

    private boolean corresponde(LancamentoFinanceiro l, Dados d) {
        return l.getTipo() == d.tipo()
                && l.getCorrigeId() == null
                && Objects.equals(l.getCategoriaId(), d.categoriaId())
                && l.getValor().compareTo(d.valor()) == 0
                && Objects.equals(l.getDescricao(), d.descricao())
                && Objects.equals(l.getDataVencimento(), d.dataVencimento())
                && Objects.equals(l.getDataPagamento(), d.dataPagamento())
                && l.getFormaPagamento() == d.formaPagamento()
                && Objects.equals(l.getObservacoes(), d.observacoes())
                && Objects.equals(l.getAgendamentoId(), d.agendamentoId())
                && Objects.equals(l.getClienteId(), d.clienteId());
    }

    private void exigirChave(UUID chave) {
        if (chave == null) {
            throw new LancamentoInvalidoException("O cabeçalho Idempotency-Key é obrigatório.");
        }
    }

    LancamentoConflitoException chaveReutilizada() {
        return new LancamentoConflitoException(
                "A chave de idempotência já foi usada em outra requisição.");
    }

    private LancamentoConflitoException estadoAlterado() {
        return new LancamentoConflitoException(
                "O lançamento foi alterado por outra operação. Atualize e tente novamente.");
    }

    // ---------- Apoio ----------

    private LancamentoFinanceiro buscarDaUsuaria(Long id, Long usuarioId) {
        if (id == null || id <= 0) {
            throw new LancamentoNaoEncontradoException();
        }
        return lancamentoRepository.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(LancamentoNaoEncontradoException::new);
    }

    private LancamentoFinanceiro gravarNovo(LancamentoFinanceiro lancamento) {
        try {
            return lancamentoRepository.saveAndFlush(lancamento);
        }
        catch (DataIntegrityViolationException ex) {
            for (Throwable t = ex; t != null; t = t.getCause()) {
                if (t.getMessage() != null && t.getMessage().contains(CHAVE_UNICA)) {
                    throw chaveReutilizada();
                }
            }
            throw ex;
        }
    }

    private LocalDate hoje() {
        return LocalDate.now(clock.withZone(FUSO_NEGOCIO));
    }

    private Instant agora() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static String paraTexto(LocalDate data) {
        return data == null ? null : data.toString();
    }

    private static Map<String, Object> de(Object anterior, Object novo) {
        Map<String, Object> mudanca = new LinkedHashMap<>();
        mudanca.put("de", anterior);
        mudanca.put("para", novo);
        return mudanca;
    }

    private static void registrarSeMudou(Map<String, Object> alteracoes, String campo, Object anterior,
            Object novo) {
        if (!Objects.equals(anterior, novo)) {
            alteracoes.put(campo, de(anterior, novo));
        }
    }

    private String json(Map<String, Object> valores) {
        return jsonMapper.writeValueAsString(valores);
    }

    LancamentoResponse montar(LancamentoFinanceiro lancamento) {
        Map<Long, LancamentoConsultas.Detalhe> detalhes =
                consultas.detalhes(lancamento.getUsuarioId(), List.of(lancamento.getId()));
        return paraResposta(lancamento, detalhes.get(lancamento.getId()));
    }

    private LancamentoResponse paraResposta(LancamentoFinanceiro l, LancamentoConsultas.Detalhe detalhe) {
        return new LancamentoResponse(
                l.getId(), l.getTipo(), l.getStatus(),
                detalhe == null || detalhe.categoriaId() == null ? l.getCategoriaId() : detalhe.categoriaId(),
                detalhe == null ? null : detalhe.categoriaNome(),
                detalhe == null || detalhe.agendamentoId() == null ? l.getAgendamentoId() : detalhe.agendamentoId(),
                detalhe == null ? l.getClienteId() : detalhe.clienteId(),
                detalhe == null ? null : detalhe.clienteNome(),
                l.getDescricao(), l.getValor(), l.getDataVencimento(), l.getDataPagamento(),
                l.getFormaPagamento(), l.getMotivoCancelamento(),
                noFusoDeNegocio(l.getDataCancelamento()), l.getObservacoes(),
                noFusoDeNegocio(l.getDataCriacao()), noFusoDeNegocio(l.getDataAtualizacao()),
                l.getOrigemId(), l.getCorrigeId(), l.getDespesaRecorrenteId(), l.getCompetencia());
    }

    private HistoricoResponse paraHistorico(LancamentoConsultas.EventoHistorico e) {
        JsonNode alteracoes = e.alteracoes() == null ? null : jsonMapper.readTree(e.alteracoes());
        return new HistoricoResponse(e.id(), e.tipoEvento(), e.statusAnterior(), e.statusNovo(), alteracoes,
                e.motivo(), e.origem(), noFusoDeNegocio(e.dataAlteracao()));
    }

    private static OffsetDateTime noFusoDeNegocio(Instant instante) {
        return instante == null ? null : instante.atZone(FUSO_NEGOCIO).toOffsetDateTime();
    }
}
