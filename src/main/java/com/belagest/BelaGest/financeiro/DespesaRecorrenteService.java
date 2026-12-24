package com.belagest.BelaGest.financeiro;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteRequest;
import com.belagest.BelaGest.financeiro.dto.DespesaRecorrenteResponse;

/**
 * Gestão das despesas recorrentes da usuária autenticada (a geração dos lançamentos é do job,
 * ver {@link GeradorDespesasRecorrentes}). Nada é excluído. Alterar ou desativar uma recorrência
 * nunca mexe nos lançamentos já gerados, e uma alteração não pode deixar de fora uma competência
 * já gerada. Alterações travam a linha da recorrência, a mesma que o job trava ao gerar.
 */
@Service
public class DespesaRecorrenteService {

    static final int ANTECEDENCIA_PADRAO = 5;
    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");

    private final DespesaRecorrenteRepository recorrenteRepository;
    private final CategoriaFinanceiraRepository categoriaRepository;
    private final UsuarioAtual usuarioAtual;
    private final Clock clock;

    public DespesaRecorrenteService(DespesaRecorrenteRepository recorrenteRepository,
            CategoriaFinanceiraRepository categoriaRepository, UsuarioAtual usuarioAtual, Clock clock) {
        this.recorrenteRepository = recorrenteRepository;
        this.categoriaRepository = categoriaRepository;
        this.usuarioAtual = usuarioAtual;
        this.clock = clock;
    }

    @Transactional
    public DespesaRecorrenteResponse criar(DespesaRecorrenteRequest request) {
        Long usuarioId = usuarioAtual.id();
        DespesaRecorrente recorrente = new DespesaRecorrente();
        recorrente.setUsuarioId(usuarioId);
        CategoriaFinanceira categoria = aplicar(recorrente, request, usuarioId);
        return paraResposta(recorrenteRepository.saveAndFlush(recorrente), categoria.getNome());
    }

    @Transactional(readOnly = true)
    public List<DespesaRecorrenteResponse> listar(Boolean ativa) {
        Long usuarioId = usuarioAtual.id();
        List<DespesaRecorrente> itens = ativa == null
                ? recorrenteRepository.findByUsuarioIdOrderByIdAsc(usuarioId)
                : recorrenteRepository.findByUsuarioIdAndAtivaOrderByIdAsc(usuarioId, ativa);
        Map<Long, String> nomes = new HashMap<>();
        categoriaRepository.listar(usuarioId, true).forEach(c -> nomes.put(c.getId(), c.getNome()));
        return itens.stream().map(r -> paraResposta(r, nomes.get(r.getCategoriaId()))).toList();
    }

    @Transactional(readOnly = true)
    public DespesaRecorrenteResponse buscar(Long id) {
        DespesaRecorrente recorrente = recorrenteRepository.findByIdAndUsuarioId(positivo(id), usuarioAtual.id())
                .orElseThrow(DespesaRecorrenteNaoEncontradaException::new);
        return paraResposta(recorrente, nomeDaCategoria(recorrente));
    }

    @Transactional
    public DespesaRecorrenteResponse atualizar(Long id, DespesaRecorrenteRequest request) {
        Long usuarioId = usuarioAtual.id();
        DespesaRecorrente recorrente = recorrenteRepository.findComBloqueioByIdAndUsuarioId(positivo(id), usuarioId)
                .orElseThrow(DespesaRecorrenteNaoEncontradaException::new);
        if (!recorrente.isAtiva()) {
            throw new LancamentoConflitoException("Somente despesas recorrentes ativas podem ser alteradas.");
        }
        CategoriaFinanceira categoria = aplicar(recorrente, request, usuarioId);

        // Os lançamentos já gerados são um instantâneo e continuam válidos: o novo período precisa cobri-los
        Object[] limites = recorrenteRepository.limitesGerados(recorrente.getId()).get(0);
        LocalDate menor = (LocalDate) limites[0];
        LocalDate maior = (LocalDate) limites[1];
        if (menor != null && recorrente.getCompetenciaInicio().isAfter(menor)) {
            throw new LancamentoConflitoException(
                    "O início não pode ser posterior à competência já gerada (" + menor.toString().substring(0, 7) + ").");
        }
        if (maior != null && recorrente.getCompetenciaFim() != null
                && recorrente.getCompetenciaFim().isBefore(maior)) {
            throw new LancamentoConflitoException(
                    "O fim não pode ser anterior à competência já gerada (" + maior.toString().substring(0, 7) + ").");
        }
        return paraResposta(recorrenteRepository.saveAndFlush(recorrente), categoria.getNome());
    }

    /** Encerra a recorrência; os lançamentos pendentes já gerados permanecem como estão. */
    @Transactional
    public DespesaRecorrenteResponse desativar(Long id) {
        DespesaRecorrente recorrente = recorrenteRepository
                .findComBloqueioByIdAndUsuarioId(positivo(id), usuarioAtual.id())
                .orElseThrow(DespesaRecorrenteNaoEncontradaException::new);
        if (!recorrente.isAtiva()) {
            throw new LancamentoConflitoException("A despesa recorrente já está desativada.");
        }
        recorrente.desativar(clock.instant().truncatedTo(ChronoUnit.MICROS));
        return paraResposta(recorrenteRepository.saveAndFlush(recorrente), nomeDaCategoria(recorrente));
    }

    // ---------- Validação e mapeamento ----------

    private CategoriaFinanceira aplicar(DespesaRecorrente recorrente, DespesaRecorrenteRequest r, Long usuarioId) {
        CategoriaFinanceira categoria = categoriaRepository.findByIdAndUsuarioId(r.categoriaId(), usuarioId)
                .orElseThrow(CategoriaNaoEncontradaException::new);
        if (!categoria.isAtiva()) {
            throw new LancamentoInvalidoException("A categoria está inativa.");
        }
        if (categoria.getTipo() != TipoCategoria.DESPESA) {
            throw new LancamentoInvalidoException("A categoria de uma despesa recorrente deve ser do tipo DESPESA.");
        }
        int dia = r.diaVencimento();
        LocalDate primeira = r.dataInicio().withDayOfMonth(1);
        if (r.dataInicio().getDayOfMonth() > dia) {
            primeira = primeira.plusMonths(1);
        }
        LocalDate ultima = null;
        if (r.dataFim() != null) {
            if (r.dataFim().isBefore(r.dataInicio())) {
                throw new LancamentoInvalidoException("A data final não pode ser anterior à data de início.");
            }
            ultima = r.dataFim().withDayOfMonth(1);
            if (r.dataFim().getDayOfMonth() < dia) {
                ultima = ultima.minusMonths(1);
            }
            if (ultima.isBefore(primeira)) {
                throw new LancamentoInvalidoException("O período informado não contém nenhum vencimento.");
            }
        }
        recorrente.setCategoriaId(categoria.getId());
        recorrente.setDescricao(r.descricao().trim());
        recorrente.setValor(r.valor().setScale(2));
        recorrente.setDiaVencimento(dia);
        recorrente.setAntecedenciaDias(r.antecedenciaDias() == null ? ANTECEDENCIA_PADRAO : r.antecedenciaDias());
        recorrente.setCompetenciaInicio(primeira);
        recorrente.setCompetenciaFim(ultima);
        return categoria;
    }

    private static Long positivo(Long id) {
        if (id == null || id <= 0) {
            throw new DespesaRecorrenteNaoEncontradaException();
        }
        return id;
    }

    private String nomeDaCategoria(DespesaRecorrente r) {
        return categoriaRepository.findByIdAndUsuarioId(r.getCategoriaId(), r.getUsuarioId())
                .map(CategoriaFinanceira::getNome).orElse(null);
    }

    private DespesaRecorrenteResponse paraResposta(DespesaRecorrente r, String categoriaNome) {
        return new DespesaRecorrenteResponse(r.getId(), r.getDescricao(), r.getValor(), r.getCategoriaId(),
                categoriaNome, r.getDiaVencimento(), r.getAntecedenciaDias(), r.getCompetenciaInicio(),
                r.getCompetenciaFim(), r.isAtiva(), noFuso(r.getDataDesativacao()), noFuso(r.getDataCriacao()),
                noFuso(r.getDataAtualizacao()));
    }

    private static OffsetDateTime noFuso(Instant instante) {
        return instante == null ? null : instante.atZone(FUSO_NEGOCIO).toOffsetDateTime();
    }
}
