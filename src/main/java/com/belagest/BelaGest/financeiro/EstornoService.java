package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.financeiro.LancamentoFinanceiroService.Resultado;
import com.belagest.BelaGest.financeiro.dto.CorrecaoRequest;
import com.belagest.BelaGest.financeiro.dto.EstornoRequest;
import com.belagest.BelaGest.financeiro.integracao.ConsultaAgendamento;
import com.belagest.BelaGest.financeiro.integracao.ResumoAgendamento;
import com.belagest.BelaGest.financeiro.integracao.SituacaoAgendamento;
import com.belagest.BelaGest.shared.AgendaBloqueio;

/**
 * Estornos de receitas pagas e correção de estornos incorretos.
 *
 * <p>Ordem de locks, igual em toda operação: (1) a usuária ({@link AgendaBloqueio}); (2) a linha da
 * receita de origem; (3) releitura da receita e da soma dos estornos já pagos; (4) validações;
 * (5) inserção do estorno e do histórico, na mesma transação. Como o lock da usuária já serializa
 * as operações dela, o lock da linha da receita protege o limite cumulativo mesmo de caminhos
 * futuros que não passem pelo primeiro lock.
 *
 * <p>Estornos e receitas compensatórias são sempre pagos, nunca editados nem cancelados, e guardam a
 * chave de idempotência na própria linha (obrigatória). Categoria, agendamento e cliente do estorno
 * são sempre os da receita de origem: nada disso é copiado.
 */
@Service
public class EstornoService {

    static final String ORIGEM_USUARIO = "USUARIO";
    static final String ORIGEM_CANCELAMENTO = "CANCELAMENTO_AGENDAMENTO";

    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");
    private static final String CHAVE_UNICA = "uk_lancamento_idempotencia";
    private static final String CORRECAO_UNICA = "uk_lancamento_correcao_unica";
    private static final int TAMANHO_DESCRICAO = 150;

    private final LancamentoFinanceiroRepository lancamentoRepository;
    private final LancamentoConsultas consultas;
    private final LancamentoFinanceiroService lancamentos;
    private final ConsultaAgendamento agendamentos;
    private final AgendaBloqueio agendaBloqueio;
    private final UsuarioAtual usuarioAtual;
    private final Clock clock;

    public EstornoService(
            LancamentoFinanceiroRepository lancamentoRepository,
            LancamentoConsultas consultas,
            LancamentoFinanceiroService lancamentos,
            ConsultaAgendamento agendamentos,
            AgendaBloqueio agendaBloqueio,
            UsuarioAtual usuarioAtual,
            Clock clock) {
        this.lancamentoRepository = lancamentoRepository;
        this.consultas = consultas;
        this.lancamentos = lancamentos;
        this.agendamentos = agendamentos;
        this.agendaBloqueio = agendaBloqueio;
        this.usuarioAtual = usuarioAtual;
        this.clock = clock;
    }

    // ---------- Estorno avulso ----------

    @Transactional
    public Resultado estornar(Long receitaId, EstornoRequest request, UUID chave) {
        Long usuarioId = usuarioAtual.id();
        exigirChave(chave);
        agendaBloqueio.bloquear(usuarioId);

        // A repetição é reconhecida antes das validações de saldo, que já refletem o próprio estorno
        Optional<LancamentoFinanceiro> existente =
                lancamentoRepository.findByUsuarioIdAndChaveIdempotencia(usuarioId, chave);
        if (existente.isPresent()) {
            LancamentoFinanceiro e = existente.get();
            boolean mesmoEstorno = e.getTipo() == TipoLancamento.ESTORNO
                    && e.getOrigemId().equals(receitaId)
                    && e.getValor().compareTo(request.valorEstorno()) == 0
                    && e.getDataPagamento().equals(request.dataPagamentoEstorno())
                    && e.getFormaPagamento() == request.formaPagamentoEstorno();
            if (mesmoEstorno) {
                return new Resultado(lancamentos.montar(e), true);
            }
            throw lancamentos.chaveReutilizada();
        }

        LancamentoFinanceiro estorno = registrar(usuarioId, receitaId, null, request.valorEstorno(),
                request.dataPagamentoEstorno(), request.formaPagamentoEstorno(), chave, ORIGEM_USUARIO);
        return new Resultado(lancamentos.montar(estorno), false);
    }

    /**
     * Núcleo do estorno; exige a transação e o lock da usuária do chamador. Quando
     * {@code agendamentoEsperado} é informado, a receita precisa pertencer a esse agendamento.
     */
    LancamentoFinanceiro registrar(Long usuarioId, Long receitaId, Long agendamentoEsperado, BigDecimal valor,
            LocalDate dataPagamento, FormaPagamento forma, UUID chave, String origemEvento) {
        if (valor == null || valor.signum() <= 0 || valor.stripTrailingZeros().scale() > 2) {
            throw new LancamentoInvalidoException(
                    "O valor do estorno deve ser maior que zero, com no máximo 2 casas decimais.");
        }
        if (dataPagamento == null || forma == null) {
            throw new LancamentoInvalidoException(
                    "A data e a forma de pagamento do estorno são obrigatórias.");
        }
        BigDecimal valorEstorno = valor.setScale(2, RoundingMode.UNNECESSARY);

        if (receitaId == null || receitaId <= 0) {
            throw new LancamentoNaoEncontradoException();
        }
        // (2) lock da linha e (3) releitura sob o lock
        LancamentoFinanceiro receita = lancamentoRepository
                .findComBloqueioByIdAndUsuarioId(receitaId, usuarioId)
                .orElseThrow(LancamentoNaoEncontradoException::new);
        if (agendamentoEsperado != null && !agendamentoEsperado.equals(receita.getAgendamentoId())) {
            throw new ReferenciaNaoEncontradaException("Receita não encontrada neste agendamento.");
        }

        // (4) validações
        if (receita.getTipo() != TipoLancamento.RECEITA || receita.getStatus() != StatusLancamento.PAGO) {
            throw new LancamentoConflitoException("Somente receitas pagas podem ser estornadas.");
        }
        if (dataPagamento.isAfter(hoje())) {
            throw new LancamentoInvalidoException("A data do estorno não pode estar no futuro.");
        }
        if (dataPagamento.isBefore(receita.getDataPagamento())) {
            throw new LancamentoInvalidoException(
                    "A data do estorno não pode ser anterior à data do pagamento da receita.");
        }
        BigDecimal jaEstornado = lancamentoRepository.somarEstornos(usuarioId, receita.getId(),
                TipoLancamento.ESTORNO, StatusLancamento.PAGO);
        BigDecimal restante = receita.getValor().subtract(jaEstornado);
        if (valorEstorno.compareTo(restante) > 0) {
            throw new LancamentoConflitoException("O estorno excede o valor ainda estornável da receita (R$ "
                    + restante.setScale(2, RoundingMode.HALF_UP) + ").");
        }

        // (5) estorno e histórico
        LancamentoFinanceiro estorno = new LancamentoFinanceiro();
        estorno.setUsuarioId(usuarioId);
        estorno.setTipo(TipoLancamento.ESTORNO);
        estorno.setStatus(StatusLancamento.PAGO);
        estorno.setOrigemId(receita.getId());
        estorno.setDescricao(descricao("Estorno: ", receita.getDescricao()));
        estorno.setValor(valorEstorno);
        estorno.setDataPagamento(dataPagamento);
        estorno.setFormaPagamento(forma);
        estorno.setChaveIdempotencia(chave);
        LancamentoFinanceiro salvo = gravar(estorno);
        consultas.registrarEvento(usuarioId, salvo.getId(), "CRIACAO", null, StatusLancamento.PAGO, null, null,
                origemEvento, agora());
        return salvo;
    }

    // ---------- Correção de estorno ----------

    @Transactional
    public Resultado corrigir(Long estornoId, CorrecaoRequest request, UUID chave) {
        Long usuarioId = usuarioAtual.id();
        exigirChave(chave);
        agendaBloqueio.bloquear(usuarioId);

        Optional<LancamentoFinanceiro> existente =
                lancamentoRepository.findByUsuarioIdAndChaveIdempotencia(usuarioId, chave);
        if (existente.isPresent()) {
            LancamentoFinanceiro c = existente.get();
            boolean mesmaCorrecao = estornoId.equals(c.getCorrigeId())
                    && c.getValor().compareTo(request.valorCorrecao()) == 0
                    && c.getDataPagamento().equals(request.dataPagamentoCorrecao())
                    && c.getFormaPagamento() == request.formaPagamentoCorrecao();
            if (mesmaCorrecao) {
                return new Resultado(lancamentos.montar(c), true);
            }
            throw lancamentos.chaveReutilizada();
        }

        if (estornoId == null || estornoId <= 0) {
            throw new LancamentoNaoEncontradoException();
        }
        LancamentoFinanceiro estorno = lancamentoRepository.findByIdAndUsuarioId(estornoId, usuarioId)
                .orElseThrow(LancamentoNaoEncontradoException::new);
        if (estorno.getTipo() != TipoLancamento.ESTORNO) {
            throw new LancamentoConflitoException("Somente estornos podem ser corrigidos.");
        }
        if (request.valorCorrecao().compareTo(estorno.getValor()) != 0) {
            throw new LancamentoInvalidoException("O valor da correção deve ser igual ao valor do estorno (R$ "
                    + estorno.getValor().setScale(2, RoundingMode.HALF_UP) + ").");
        }
        if (request.dataPagamentoCorrecao().isAfter(hoje())) {
            throw new LancamentoInvalidoException("A data do pagamento da correção não pode estar no futuro.");
        }
        if (lancamentoRepository.existsByCorrigeIdAndUsuarioId(estorno.getId(), usuarioId)) {
            throw estornoJaCorrigido();
        }

        // Categoria e atribuição (agendamento ou cliente) são as da receita original
        LancamentoFinanceiro origem = lancamentoRepository
                .findComBloqueioByIdAndUsuarioId(estorno.getOrigemId(), usuarioId)
                .orElseThrow(LancamentoNaoEncontradoException::new);
        if (origem.getAgendamentoId() != null) {
            ResumoAgendamento agendamento = agendamentos.resumir(usuarioId, origem.getAgendamentoId())
                    .orElseThrow(() -> new ReferenciaNaoEncontradaException("Agendamento não encontrado."));
            if (agendamento.situacao() == SituacaoAgendamento.CANCELADO) {
                throw new LancamentoConflitoException(
                        "O agendamento está cancelado e não pode receber a correção do estorno.");
            }
            lancamentos.validarSaldo(usuarioId, agendamento, estorno.getValor());
        }

        LancamentoFinanceiro correcao = new LancamentoFinanceiro();
        correcao.setUsuarioId(usuarioId);
        correcao.setTipo(TipoLancamento.RECEITA);
        correcao.setStatus(StatusLancamento.PAGO);
        correcao.setCategoriaId(origem.getCategoriaId());
        correcao.setAgendamentoId(origem.getAgendamentoId());
        correcao.setClienteId(origem.getClienteId());
        correcao.setCorrigeId(estorno.getId());
        correcao.setDescricao(descricao("Correção de estorno: ", origem.getDescricao()));
        correcao.setValor(estorno.getValor());
        correcao.setDataPagamento(request.dataPagamentoCorrecao());
        correcao.setFormaPagamento(request.formaPagamentoCorrecao());
        correcao.setChaveIdempotencia(chave);
        LancamentoFinanceiro salva = gravar(correcao);
        consultas.registrarEvento(usuarioId, salva.getId(), "CRIACAO", null, StatusLancamento.PAGO, null, null,
                ORIGEM_USUARIO, agora());
        return new Resultado(lancamentos.montar(salva), false);
    }

    // ---------- Apoio ----------

    private void exigirChave(UUID chave) {
        if (chave == null) {
            throw new LancamentoInvalidoException("O cabeçalho Idempotency-Key é obrigatório.");
        }
    }

    private LancamentoConflitoException estornoJaCorrigido() {
        return new LancamentoConflitoException("O estorno já foi corrigido.");
    }

    private LancamentoFinanceiro gravar(LancamentoFinanceiro lancamento) {
        try {
            return lancamentoRepository.saveAndFlush(lancamento);
        }
        catch (DataIntegrityViolationException ex) {
            for (Throwable t = ex; t != null; t = t.getCause()) {
                String mensagem = t.getMessage();
                if (mensagem != null && mensagem.contains(CHAVE_UNICA)) {
                    throw lancamentos.chaveReutilizada();
                }
                if (mensagem != null && mensagem.contains(CORRECAO_UNICA)) {
                    throw estornoJaCorrigido();
                }
            }
            throw ex;
        }
    }

    // A descrição tem no máximo 150 caracteres e não termina em espaço (ck_lancamento_descricao)
    private static String descricao(String prefixo, String original) {
        String completa = prefixo + original;
        if (completa.length() > TAMANHO_DESCRICAO) {
            completa = completa.substring(0, TAMANHO_DESCRICAO);
        }
        return completa.strip();
    }

    private LocalDate hoje() {
        return LocalDate.now(clock.withZone(FUSO_NEGOCIO));
    }

    private Instant agora() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
