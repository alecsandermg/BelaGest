package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.financeiro.integracao.CancelamentoFinanceiro;
import com.belagest.BelaGest.financeiro.integracao.EstornoRegistrado;
import com.belagest.BelaGest.financeiro.integracao.EstornoSolicitado;
import com.belagest.BelaGest.financeiro.integracao.FormaPagamentoEstorno;
import com.belagest.BelaGest.financeiro.integracao.ReceitaEstornavel;

/**
 * Resolução financeira do cancelamento de um agendamento. Os métodos que escrevem rodam na
 * transação do cancelamento, depois do lock da usuária: nenhum abre transação própria que pudesse
 * confirmar antes do restante.
 *
 * <p>A chave de idempotência de cada estorno é derivada da chave do cancelamento e da posição do
 * estorno na requisição, então estornos parciais da mesma receita no mesmo cancelamento têm chaves
 * distintas e uma repetição do cancelamento nunca duplica nenhum deles.
 */
@Component
class CancelamentoFinanceiroJpa implements CancelamentoFinanceiro {

    private static final String MOTIVO_BAIXA = "Agendamento cancelado";

    private final LancamentoFinanceiroRepository lancamentoRepository;
    private final LancamentoConsultas consultas;
    private final EstornoService estornos;
    private final Clock clock;

    CancelamentoFinanceiroJpa(LancamentoFinanceiroRepository lancamentoRepository, LancamentoConsultas consultas,
            EstornoService estornos, Clock clock) {
        this.lancamentoRepository = lancamentoRepository;
        this.consultas = consultas;
        this.estornos = estornos;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<ReceitaEstornavel> receitasEstornaveis(Long usuarioId, Long agendamentoId) {
        List<LancamentoFinanceiro> receitas = lancamentoRepository
                .findByUsuarioIdAndAgendamentoIdAndTipoAndStatusOrderByIdAsc(usuarioId, agendamentoId,
                        TipoLancamento.RECEITA, StatusLancamento.PAGO);
        if (receitas.isEmpty()) {
            return List.of();
        }
        Map<Long, BigDecimal> estornado = new HashMap<>();
        for (Object[] linha : lancamentoRepository.somarEstornosPorOrigem(usuarioId,
                receitas.stream().map(LancamentoFinanceiro::getId).toList(), TipoLancamento.ESTORNO,
                StatusLancamento.PAGO)) {
            estornado.put((Long) linha[0], (BigDecimal) linha[1]);
        }
        return receitas.stream().map(r -> {
            BigDecimal jaEstornado = estornado.getOrDefault(r.getId(), BigDecimal.ZERO);
            return new ReceitaEstornavel(r.getId(), r.getDescricao(), r.getValor(), r.getDataPagamento(),
                    FormaPagamentoEstorno.valueOf(r.getFormaPagamento().name()), jaEstornado,
                    r.getValor().subtract(jaEstornado));
        }).toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<EstornoRegistrado> registrarEstornos(Long usuarioId, Long agendamentoId,
            List<EstornoSolicitado> solicitados, UUID chave) {
        if (solicitados.isEmpty()) {
            return List.of();
        }
        if (chave == null) {
            throw new LancamentoInvalidoException("O cabeçalho Idempotency-Key é obrigatório.");
        }
        List<EstornoRegistrado> registrados = new ArrayList<>();
        for (int i = 0; i < solicitados.size(); i++) {
            EstornoSolicitado s = solicitados.get(i);
            if (s.formaPagamentoEstorno() == null) {
                throw new LancamentoInvalidoException("A forma de pagamento do estorno é obrigatória.");
            }
            LancamentoFinanceiro estorno = estornos.registrar(usuarioId, s.receitaId(), agendamentoId,
                    s.valorEstorno(), s.dataPagamentoEstorno(),
                    FormaPagamento.valueOf(s.formaPagamentoEstorno().name()), chaveDoEstorno(chave, i),
                    EstornoService.ORIGEM_CANCELAMENTO);
            registrados.add(paraRegistrado(estorno));
        }
        return registrados;
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<EstornoRegistrado> estornosDaOperacao(Long usuarioId, UUID chave, int quantidade) {
        List<EstornoRegistrado> registrados = new ArrayList<>();
        for (int i = 0; i < quantidade; i++) {
            lancamentoRepository.findByUsuarioIdAndChaveIdempotencia(usuarioId, chaveDoEstorno(chave, i))
                    .ifPresent(e -> registrados.add(paraRegistrado(e)));
        }
        return registrados;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> cancelarReceitasPendentes(Long usuarioId, Long agendamentoId) {
        List<Long> ids = lancamentoRepository
                .findPendentesComBloqueio(usuarioId, agendamentoId, StatusLancamento.PENDENTE).stream()
                .map(LancamentoFinanceiro::getId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        Instant agora = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int linhas = lancamentoRepository.cancelarPendentesDoAgendamento(usuarioId, agendamentoId,
                StatusLancamento.CANCELADO, StatusLancamento.PENDENTE, MOTIVO_BAIXA, agora);
        if (linhas != ids.size()) {
            throw new LancamentoConflitoException(
                    "Os lançamentos do agendamento foram alterados por outra operação. Tente novamente.");
        }
        for (Long id : ids) {
            consultas.registrarEvento(usuarioId, id, "TRANSICAO_STATUS", StatusLancamento.PENDENTE,
                    StatusLancamento.CANCELADO, null, MOTIVO_BAIXA, EstornoService.ORIGEM_CANCELAMENTO, agora);
        }
        return ids;
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<Long> receitasPendentesCanceladas(Long usuarioId, Long agendamentoId) {
        return consultas.receitasCanceladasPeloCancelamento(usuarioId, agendamentoId);
    }

    private static UUID chaveDoEstorno(UUID chaveDoCancelamento, int posicao) {
        return UUID.nameUUIDFromBytes(
                ("cancelamento:" + chaveDoCancelamento + ":" + posicao).getBytes(StandardCharsets.UTF_8));
    }

    private static EstornoRegistrado paraRegistrado(LancamentoFinanceiro e) {
        return new EstornoRegistrado(e.getId(), e.getOrigemId(), e.getValor(), e.getDataPagamento(),
                FormaPagamentoEstorno.valueOf(e.getFormaPagamento().name()));
    }
}
