package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.financeiro.integracao.CancelamentoFinanceiro;
import com.belagest.BelaGest.financeiro.integracao.EstornoRegistrado;
import com.belagest.BelaGest.financeiro.integracao.EstornoSolicitado;
import com.belagest.BelaGest.financeiro.integracao.ReceitaEstornavel;
import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoInativoException;
import com.belagest.BelaGest.servico.ServicoNaoEncontradoException;
import com.belagest.BelaGest.servico.ServicoRepository;
import com.belagest.BelaGest.shared.AgendaBloqueio;
import com.belagest.BelaGest.shared.ChaveIdempotenciaReutilizadaException;
import com.belagest.BelaGest.shared.IdempotenciaOperacoes;
import com.belagest.BelaGest.usuario.Usuario;

/**
 * Regras de negócio da agenda. Toda operação que altera a agenda adquire primeiro o lock
 * da linha da usuária (ver {@link AgendaBloqueio}) e só então verifica disponibilidade e
 * persiste, na mesma transação. A proprietária vem sempre de {@link UsuarioAtual}.
 */
@Service
public class AgendamentoService {

    private static final Long SEM_EXCLUSAO = 0L;
    private static final String OPERACAO_CANCELAR = "CANCELAR_AGENDAMENTO";

    private static final Set<AgendamentoStatus> EDITAVEIS =
            Set.of(AgendamentoStatus.AGENDADO, AgendamentoStatus.CONFIRMADO);

    private static final Map<AgendamentoStatus, Set<AgendamentoStatus>> TRANSICOES = Map.of(
            AgendamentoStatus.AGENDADO, Set.of(AgendamentoStatus.CONFIRMADO, AgendamentoStatus.CANCELADO),
            AgendamentoStatus.CONFIRMADO, Set.of(AgendamentoStatus.CONCLUIDO, AgendamentoStatus.CANCELADO),
            AgendamentoStatus.CONCLUIDO, Set.of(),
            AgendamentoStatus.CANCELADO, Set.of());

    private final AgendamentoRepository agendamentoRepository;
    private final AgendamentoServicoRepository agendamentoServicoRepository;
    private final AgendamentoStatusHistoricoRepository historicoRepository;
    private final ClienteRepository clienteRepository;
    private final ServicoRepository servicoRepository;
    private final AgendaBloqueio agendaBloqueio;
    private final RecebimentosAgendamento recebimentos;
    private final CancelamentoFinanceiro financeiro;
    private final IdempotenciaOperacoes idempotencia;
    private final UsuarioAtual usuarioAtual;
    private final Clock clock;

    public AgendamentoService(
            AgendamentoRepository agendamentoRepository,
            AgendamentoServicoRepository agendamentoServicoRepository,
            AgendamentoStatusHistoricoRepository historicoRepository,
            ClienteRepository clienteRepository,
            ServicoRepository servicoRepository,
            AgendaBloqueio agendaBloqueio,
            RecebimentosAgendamento recebimentos,
            CancelamentoFinanceiro financeiro,
            IdempotenciaOperacoes idempotencia,
            UsuarioAtual usuarioAtual,
            Clock clock) {
        this.agendamentoRepository = agendamentoRepository;
        this.agendamentoServicoRepository = agendamentoServicoRepository;
        this.historicoRepository = historicoRepository;
        this.clienteRepository = clienteRepository;
        this.servicoRepository = servicoRepository;
        this.agendaBloqueio = agendaBloqueio;
        this.recebimentos = recebimentos;
        this.financeiro = financeiro;
        this.idempotencia = idempotencia;
        this.usuarioAtual = usuarioAtual;
        this.clock = clock;
    }

    // ---------- Criação e edição ----------

    @Transactional
    public AgendamentoResultado criar(AgendamentoComando comando) {
        Long usuarioId = usuarioAtual.id();
        validarComando(comando);
        Instant inicio = normalizar(comando.dataHoraInicio());
        validarInicio(inicio, true);

        Usuario usuaria = agendaBloqueio.bloquear(usuarioId);

        Cliente cliente = clienteDaUsuaria(usuarioId, comando.clienteId());
        List<Servico> servicos = new ArrayList<>();
        for (Long servicoId : comando.servicoIds()) {
            servicos.add(servicoAtivoDaUsuaria(usuarioId, servicoId));
        }
        long minutos = servicos.stream().mapToLong(Servico::getDuracaoMinutos).sum();
        verificarDisponibilidade(usuarioId, inicio, minutos, SEM_EXCLUSAO);

        Agendamento agendamento = new Agendamento();
        agendamento.setUsuario(usuaria);
        agendamento.setCliente(cliente);
        agendamento.setDataHoraInicio(inicio);
        agendamento.setStatus(AgendamentoStatus.AGENDADO);
        agendamento.setObservacoes(normalizarTexto(comando.observacoes()));
        agendamentoRepository.saveAndFlush(agendamento);

        List<AgendamentoServico> itens = new ArrayList<>();
        for (Servico servico : servicos) {
            itens.add(agendamentoServicoRepository.save(novoItem(agendamento, servico)));
        }
        registrarHistorico(agendamento, null, AgendamentoStatus.AGENDADO, null, usuaria);

        return paraResultado(agendamento, itens);
    }

    @Transactional
    public AgendamentoResultado atualizar(Long id, AgendamentoComando comando) {
        Long usuarioId = usuarioAtual.id();
        validarComando(comando);
        Instant inicio = normalizar(comando.dataHoraInicio());

        agendaBloqueio.bloquear(usuarioId);

        Agendamento agendamento = agendamentoDaUsuaria(usuarioId, id);
        if (!EDITAVEIS.contains(agendamento.getStatus())) {
            throw new AgendamentoNaoEditavelException(agendamento.getStatus());
        }
        // Só uma nova data/hora precisa estar no futuro; editar outros campos de um agendamento
        // cujo horário já passou continua permitido.
        validarInicio(inicio, !inicio.equals(agendamento.getDataHoraInicio()));

        Cliente cliente = clienteDaUsuaria(usuarioId, comando.clienteId());

        List<AgendamentoServico> atuais = agendamentoServicoRepository
                .findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(agendamento.getId(), usuarioId);
        Map<Long, AgendamentoServico> atuaisPorServico = new HashMap<>();
        for (AgendamentoServico item : atuais) {
            atuaisPorServico.put(item.getServico().getId(), item);
        }

        // Serviços já presentes mantêm os valores aplicados (mesmo se hoje estiverem inativos);
        // só os recém-adicionados precisam estar ativos e usam o preço/duração atuais.
        List<AgendamentoServico> finais = new ArrayList<>();
        List<AgendamentoServico> novos = new ArrayList<>();
        for (Long servicoId : comando.servicoIds()) {
            AgendamentoServico existente = atuaisPorServico.get(servicoId);
            if (existente != null) {
                finais.add(existente);
            }
            else {
                AgendamentoServico novo = novoItem(agendamento, servicoAtivoDaUsuaria(usuarioId, servicoId));
                finais.add(novo);
                novos.add(novo);
            }
        }
        Set<Long> solicitados = new HashSet<>(comando.servicoIds());
        List<AgendamentoServico> removidos = atuais.stream()
                .filter(item -> !solicitados.contains(item.getServico().getId()))
                .toList();

        long minutos = finais.stream().mapToLong(AgendamentoServico::getDuracaoAplicada).sum();

        // Com o lock já adquirido, relê o recebido: o novo total (valores aplicados dos serviços
        // mantidos + preço atual dos recém-adicionados) nunca pode ficar abaixo dele
        BigDecimal novoTotal = finais.stream().map(AgendamentoServico::getPrecoAplicado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal recebido = recebimentos.valorLiquidoRecebido(usuarioId, agendamento.getId());
        if (novoTotal.compareTo(recebido) < 0) {
            throw new AgendamentoTotalAbaixoDoRecebidoException(novoTotal, recebido);
        }

        verificarDisponibilidade(usuarioId, inicio, minutos, agendamento.getId());

        agendamento.setCliente(cliente);
        agendamento.setDataHoraInicio(inicio);
        agendamento.setObservacoes(normalizarTexto(comando.observacoes()));
        removidos.forEach(agendamentoServicoRepository::delete);
        novos.forEach(agendamentoServicoRepository::save);
        agendamentoRepository.saveAndFlush(agendamento);

        return paraResultado(agendamento, finais);
    }

    // ---------- Status ----------

    @Transactional
    public AgendamentoResultado confirmar(Long id) {
        return alterarStatus(id, AgendamentoStatus.CONFIRMADO, null);
    }

    @Transactional
    public AgendamentoResultado concluir(Long id) {
        return alterarStatus(id, AgendamentoStatus.CONCLUIDO, null);
    }

    /**
     * Cancela sem excluir fisicamente; o horário é liberado porque CANCELADO não bloqueia. Sem
     * estornos: só cancela se não houver valor líquido recebido. Segue as mesmas regras de
     * idempotência de cancelarComEstornos (chave obrigatória).
     */
    @Transactional
    public AgendamentoResultado cancelar(Long id, String motivo, UUID chave) {
        return cancelarComEstornos(id, new AgendamentoCancelamentoComando(motivo, List.of()), chave).agendamento();
    }

    /** Receitas pagas do agendamento com o que já foi estornado e o que ainda pode ser. */
    @Transactional(readOnly = true)
    public List<ReceitaEstornavel> receitasEstornaveis(Long id) {
        Long usuarioId = usuarioAtual.id();
        Agendamento agendamento = agendamentoDaUsuaria(usuarioId, id);
        return financeiro.receitasEstornaveis(usuarioId, agendamento.getId());
    }

    /**
     * Cancelamento atômico: estornos, baixa das receitas pendentes e mudança de status na mesma
     * transação. Qualquer falha desfaz tudo. A operação inteira é idempotente pela chave
     * (sempre obrigatória, com ou sem estornos): a repetição idêntica devolve o resultado original sem
     * gravar nada; a mesma chave com outro pedido é conflito.
     */
    @Transactional
    public AgendamentoCancelamentoResultado cancelarComEstornos(Long id, AgendamentoCancelamentoComando comando,
            UUID chave) {
        Long usuarioId = usuarioAtual.id();
        String motivo = normalizarTexto(comando.motivo());
        List<EstornoSolicitado> solicitados = comando.estornos();
        if (chave == null) {
            throw new AgendamentoInvalidoException("O cabeçalho Idempotency-Key é obrigatório.");
        }
        String impressao = impressaoDoCancelamento(id, motivo, solicitados);

        // 1. lock da usuária
        Usuario usuaria = agendaBloqueio.bloquear(usuarioId);

        // A repetição é reconhecida antes de validar o status, que já reflete o cancelamento original
        var jaExecutada = idempotencia.buscar(usuarioId, chave);
        if (jaExecutada.isPresent()) {
            var registro = jaExecutada.get();
            if (!OPERACAO_CANCELAR.equals(registro.operacao()) || !id.equals(registro.recursoId())
                    || !impressao.equals(registro.impressao())) {
                throw new ChaveIdempotenciaReutilizadaException();
            }
            Agendamento cancelado = agendamentoDaUsuaria(usuarioId, id);
            return new AgendamentoCancelamentoResultado(
                    paraResultado(cancelado, itensDe(cancelado.getId(), usuarioId)),
                    financeiro.estornosDaOperacao(usuarioId, chave, solicitados.size()),
                    financeiro.receitasPendentesCanceladas(usuarioId, cancelado.getId()),
                    true);
        }

        // 2. trava e relê o agendamento; 3. o status precisa permitir o cancelamento
        Agendamento agendamento = agendamentoRepository.findComBloqueioByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(AgendamentoNaoEncontradoException::new);
        AgendamentoStatus anterior = agendamento.getStatus();
        if (!TRANSICOES.get(anterior).contains(AgendamentoStatus.CANCELADO)) {
            throw new TransicaoStatusInvalidaException(anterior, AgendamentoStatus.CANCELADO);
        }

        // 4 e 5. valida os estornos contra as receitas pagas do agendamento e os registra
        List<EstornoRegistrado> estornos = financeiro.registrarEstornos(usuarioId, agendamento.getId(),
                solicitados, chave);

        // 6 e 7. todo o valor recebido precisa ter sido devolvido
        BigDecimal liquido = recebimentos.valorLiquidoRecebido(usuarioId, agendamento.getId());
        if (liquido.signum() != 0) {
            throw new AgendamentoComValorRecebidoException(liquido);
        }

        // 8. baixa das receitas pendentes
        List<Long> pendentes = financeiro.cancelarReceitasPendentes(usuarioId, agendamento.getId());

        // 9 e 10. status e histórico do agendamento
        agendamento.setStatus(AgendamentoStatus.CANCELADO);
        agendamento.setDataCancelamento(clock.instant().truncatedTo(ChronoUnit.MICROS));
        agendamentoRepository.saveAndFlush(agendamento);
        registrarHistorico(agendamento, anterior, AgendamentoStatus.CANCELADO, motivo, usuaria);

        idempotencia.registrar(usuarioId, chave, OPERACAO_CANCELAR, impressao, agendamento.getId());
        return new AgendamentoCancelamentoResultado(
                paraResultado(agendamento, itensDe(agendamento.getId(), usuarioId)), estornos, pendentes, false);
    }

    // Parte canônica do pedido: o que muda o resultado entra na impressão digital da chave
    private String impressaoDoCancelamento(Long id, String motivo, List<EstornoSolicitado> estornos) {
        List<String> partes = new ArrayList<>();
        partes.add(OPERACAO_CANCELAR);
        partes.add(String.valueOf(id));
        partes.add(motivo == null ? "" : motivo);
        for (EstornoSolicitado e : estornos) {
            String valor = e.valorEstorno() == null ? "" : e.valorEstorno().stripTrailingZeros().toPlainString();
            partes.add(e.receitaId() + "|" + valor + "|" + e.dataPagamentoEstorno() + "|"
                    + e.formaPagamentoEstorno());
        }
        return IdempotenciaOperacoes.impressao(partes);
    }

    private AgendamentoResultado alterarStatus(Long id, AgendamentoStatus novo, String motivo) {
        Long usuarioId = usuarioAtual.id();
        Usuario usuaria = agendaBloqueio.bloquear(usuarioId);

        Agendamento agendamento = agendamentoDaUsuaria(usuarioId, id);
        AgendamentoStatus anterior = agendamento.getStatus();
        if (!TRANSICOES.get(anterior).contains(novo)) {
            throw new TransicaoStatusInvalidaException(anterior, novo);
        }

        agendamento.setStatus(novo);
        if (novo == AgendamentoStatus.CANCELADO) {
            agendamento.setDataCancelamento(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        agendamentoRepository.saveAndFlush(agendamento);
        registrarHistorico(agendamento, anterior, novo, motivo, usuaria);

        return paraResultado(agendamento, itensDe(agendamento.getId(), usuarioId));
    }

    // ---------- Consultas ----------

    @Transactional(readOnly = true)
    public AgendamentoResultado buscar(Long id) {
        Long usuarioId = usuarioAtual.id();
        Agendamento agendamento = agendamentoDaUsuaria(usuarioId, id);
        return paraResultado(agendamento, itensDe(agendamento.getId(), usuarioId));
    }

    /** Lista pelo início do agendamento, no intervalo semiaberto [inicio, fim). */
    @Transactional(readOnly = true)
    public List<AgendamentoResultado> listarPorPeriodo(Instant inicio, Instant fim) {
        Long usuarioId = usuarioAtual.id();
        if (inicio == null || fim == null || !inicio.isBefore(fim)) {
            throw new DataHoraAgendamentoInvalidaException("Informe um período válido, com início anterior ao fim.");
        }
        return paraResultados(usuarioId, agendamentoRepository
                .findByUsuarioIdAndDataHoraInicioGreaterThanEqualAndDataHoraInicioLessThanOrderByDataHoraInicioAscIdAsc(
                        usuarioId, inicio, fim));
    }

    @Transactional(readOnly = true)
    public List<AgendamentoResultado> listarPorCliente(Long clienteId) {
        Long usuarioId = usuarioAtual.id();
        // Sem esta verificação, cliente alheia e cliente sem agendamentos seriam indistinguíveis
        Cliente cliente = clienteDaUsuaria(usuarioId, clienteId);
        return paraResultados(usuarioId, agendamentoRepository
                .findByUsuarioIdAndClienteIdOrderByDataHoraInicioAscIdAsc(usuarioId, cliente.getId()));
    }

    // ---------- Validações e acesso a dados ----------

    private void validarComando(AgendamentoComando comando) {
        if (comando == null || comando.clienteId() == null) {
            throw new AgendamentoInvalidoException("Informe a cliente do agendamento.");
        }
        List<Long> servicoIds = comando.servicoIds();
        if (servicoIds == null || servicoIds.isEmpty()) {
            throw new AgendamentoInvalidoException("Informe ao menos um serviço.");
        }
        Set<Long> vistos = new HashSet<>();
        for (Long servicoId : servicoIds) {
            if (servicoId == null) {
                throw new AgendamentoInvalidoException("Informe apenas serviços válidos.");
            }
            if (!vistos.add(servicoId)) {
                throw new AgendamentoInvalidoException("Não é permitido repetir serviços no mesmo agendamento.");
            }
        }
    }

    private void validarInicio(Instant inicio, boolean exigirFuturo) {
        if (inicio == null) {
            throw new DataHoraAgendamentoInvalidaException("Informe a data e a hora de início.");
        }
        if (exigirFuturo && !inicio.isAfter(clock.instant())) {
            throw new DataHoraAgendamentoInvalidaException("A data e a hora de início devem estar no futuro.");
        }
    }

    // Duas transações disputando o mesmo horário comparam instantes na precisão do PostgreSQL
    private Instant normalizar(Instant instante) {
        return instante == null ? null : instante.truncatedTo(ChronoUnit.MICROS);
    }

    private void verificarDisponibilidade(Long usuarioId, Instant inicio, long minutos, Long excluirId) {
        Instant fim = inicio.plus(minutos, ChronoUnit.MINUTES);
        if (!agendamentoRepository.findIdsConflitantes(usuarioId, inicio, fim, excluirId).isEmpty()) {
            throw new AgendamentoSobrepostoException();
        }
    }

    // Toda busca por id é restrita à usuária autenticada: recurso alheio equivale a inexistente
    private Agendamento agendamentoDaUsuaria(Long usuarioId, Long id) {
        return agendamentoRepository.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(AgendamentoNaoEncontradoException::new);
    }

    private Cliente clienteDaUsuaria(Long usuarioId, Long clienteId) {
        return clienteRepository.findByIdAndUsuarioId(clienteId, usuarioId)
                .orElseThrow(ClienteNaoEncontradoException::new);
    }

    private Servico servicoAtivoDaUsuaria(Long usuarioId, Long servicoId) {
        Servico servico = servicoRepository.findByIdAndUsuarioId(servicoId, usuarioId)
                .orElseThrow(ServicoNaoEncontradoException::new);
        if (!servico.isAtivo()) {
            throw new ServicoInativoException();
        }
        return servico;
    }

    private String normalizarTexto(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }

    private AgendamentoServico novoItem(Agendamento agendamento, Servico servico) {
        AgendamentoServico item = new AgendamentoServico();
        item.setAgendamento(agendamento);
        item.setServico(servico);
        item.setPrecoAplicado(servico.getPreco());
        item.setDuracaoAplicada(servico.getDuracaoMinutos());
        return item;
    }

    private void registrarHistorico(Agendamento agendamento, AgendamentoStatus anterior,
            AgendamentoStatus novo, String motivo, Usuario autora) {
        AgendamentoStatusHistorico historico = new AgendamentoStatusHistorico();
        historico.setAgendamento(agendamento);
        historico.setStatusAnterior(anterior);
        historico.setStatusNovo(novo);
        historico.setMotivo(motivo);
        historico.setAlteradoPorUsuario(autora);
        historico.setDataAlteracao(clock.instant().truncatedTo(ChronoUnit.MICROS));
        historicoRepository.save(historico);
    }

    private List<AgendamentoServico> itensDe(Long agendamentoId, Long usuarioId) {
        return agendamentoServicoRepository
                .findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(agendamentoId, usuarioId);
    }

    // ---------- Mapeamento ----------

    private List<AgendamentoResultado> paraResultados(Long usuarioId, List<Agendamento> agendamentos) {
        if (agendamentos.isEmpty()) {
            return List.of();
        }
        List<Long> ids = agendamentos.stream().map(Agendamento::getId).toList();
        Map<Long, List<AgendamentoServico>> itensPorAgendamento = new HashMap<>();
        for (AgendamentoServico item : agendamentoServicoRepository
                .findByAgendamentoUsuarioIdAndAgendamentoIdInOrderByIdAsc(usuarioId, ids)) {
            itensPorAgendamento.computeIfAbsent(item.getAgendamento().getId(), chave -> new ArrayList<>())
                    .add(item);
        }
        return agendamentos.stream()
                .map(agendamento -> paraResultado(agendamento,
                        itensPorAgendamento.getOrDefault(agendamento.getId(), List.of())))
                .toList();
    }

    private AgendamentoResultado paraResultado(Agendamento agendamento, List<AgendamentoServico> itens) {
        long minutos = itens.stream().mapToLong(AgendamentoServico::getDuracaoAplicada).sum();
        BigDecimal total = itens.stream().map(AgendamentoServico::getPrecoAplicado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Instant inicio = agendamento.getDataHoraInicio();
        Instant fim = inicio.plus(minutos, ChronoUnit.MINUTES);

        List<AgendamentoResultado.ItemServico> servicos = itens.stream()
                .map(item -> new AgendamentoResultado.ItemServico(
                        item.getServico().getId(),
                        item.getServico().getNome(),
                        item.getPrecoAplicado(),
                        item.getDuracaoAplicada()))
                .toList();

        return new AgendamentoResultado(
                agendamento.getId(),
                agendamento.getCliente().getId(),
                agendamento.getCliente().getNome(),
                inicio,
                fim,
                agendamento.getStatus(),
                agendamento.getObservacoes(),
                agendamento.getDataCancelamento(),
                total,
                minutos,
                HorarioComercial.foraDoHorario(inicio, fim),
                servicos,
                agendamento.getDataCriacao(),
                agendamento.getDataAtualizacao());
    }
}
