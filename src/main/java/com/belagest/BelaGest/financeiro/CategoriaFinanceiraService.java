package com.belagest.BelaGest.financeiro;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.financeiro.dto.CategoriaAtualizacaoRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaRequest;
import com.belagest.BelaGest.financeiro.dto.CategoriaResponse;
import com.belagest.BelaGest.shared.AgendaBloqueio;
import com.belagest.BelaGest.usuario.Usuario;

/**
 * Categorias financeiras da usuária autenticada. Toda operação usa o id vindo de
 * {@link UsuarioAtual}; categoria de outra usuária equivale a inexistente. Mutações adquirem
 * primeiro o lock da usuária (a mesma ordem de aquisição do restante da aplicação).
 */
@Service
public class CategoriaFinanceiraService {

    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");
    private static final String INDICE_NOME_UNICO = "uk_categoria_nome_tipo";

    private final CategoriaFinanceiraRepository categoriaRepository;
    private final CategoriasPadrao categoriasPadrao;
    private final AgendaBloqueio agendaBloqueio;
    private final UsuarioAtual usuarioAtual;

    public CategoriaFinanceiraService(
            CategoriaFinanceiraRepository categoriaRepository,
            CategoriasPadrao categoriasPadrao,
            AgendaBloqueio agendaBloqueio,
            UsuarioAtual usuarioAtual) {
        this.categoriaRepository = categoriaRepository;
        this.categoriasPadrao = categoriasPadrao;
        this.agendaBloqueio = agendaBloqueio;
        this.usuarioAtual = usuarioAtual;
    }

    // Não é somente leitura: o primeiro acesso cria as categorias padrão
    @Transactional
    public List<CategoriaResponse> listar(TipoCategoria tipo, boolean incluirInativas) {
        Long usuarioId = usuarioAtual.id();
        categoriasPadrao.garantir(usuarioId);
        List<CategoriaFinanceira> categorias = tipo == null
                ? categoriaRepository.listar(usuarioId, incluirInativas)
                : categoriaRepository.listarPorTipo(usuarioId, tipo, incluirInativas);
        return categorias.stream().map(this::paraResposta).toList();
    }

    @Transactional
    public CategoriaResponse criar(CategoriaRequest request) {
        Long usuarioId = usuarioAtual.id();
        Usuario proprietaria = agendaBloqueio.bloquear(usuarioId);
        categoriasPadrao.garantir(usuarioId);

        String nome = request.nome().trim();
        if (categoriaRepository.existeNome(usuarioId, request.tipo(), nome, 0L)) {
            throw new CategoriaNomeDuplicadoException();
        }
        CategoriaFinanceira categoria = new CategoriaFinanceira();
        categoria.setUsuario(proprietaria);
        categoria.setNome(nome);
        categoria.setTipo(request.tipo());
        return paraResposta(gravar(categoria));
    }

    @Transactional
    public CategoriaResponse renomear(Long id, CategoriaAtualizacaoRequest request) {
        Long usuarioId = usuarioAtual.id();
        agendaBloqueio.bloquear(usuarioId);
        categoriasPadrao.garantir(usuarioId);
        CategoriaFinanceira categoria = buscarDaUsuaria(id, usuarioId);

        if (request.tipo() != null && request.tipo() != categoria.getTipo()) {
            throw new CategoriaTipoImutavelException();
        }
        String nome = request.nome().trim();
        if (!nome.equals(categoria.getNome())) {
            if (categoriaRepository.existeNome(usuarioId, categoria.getTipo(), nome, categoria.getId())) {
                throw new CategoriaNomeDuplicadoException();
            }
            categoria.setNome(nome);
            gravar(categoria);
        }
        return paraResposta(categoria);
    }

    /** Idempotente: sem mudança de estado não há escrita. */
    @Transactional
    public CategoriaResponse alterarAtivacao(Long id, boolean ativa) {
        Long usuarioId = usuarioAtual.id();
        agendaBloqueio.bloquear(usuarioId);
        categoriasPadrao.garantir(usuarioId);
        CategoriaFinanceira categoria = buscarDaUsuaria(id, usuarioId);

        if (categoria.isAtiva() != ativa) {
            if (!ativa && categoriaRepository.contarRecorrenciasAtivas(usuarioId, categoria.getId()) > 0) {
                throw new CategoriaEmUsoException();
            }
            categoria.setAtiva(ativa);
            gravar(categoria);
        }
        return paraResposta(categoria);
    }

    // Toda busca por id é restrita à usuária autenticada: categoria alheia equivale a inexistente
    private CategoriaFinanceira buscarDaUsuaria(Long id, Long usuarioId) {
        if (id == null || id <= 0) {
            throw new CategoriaNaoEncontradaException();
        }
        return categoriaRepository.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(CategoriaNaoEncontradaException::new);
    }

    // O flush antecipa a violação do índice único para que ela vire um conflito legível
    private CategoriaFinanceira gravar(CategoriaFinanceira categoria) {
        try {
            return categoriaRepository.saveAndFlush(categoria);
        }
        catch (DataIntegrityViolationException ex) {
            if (violaIndiceDeNome(ex)) {
                throw new CategoriaNomeDuplicadoException();
            }
            throw ex;
        }
    }

    private boolean violaIndiceDeNome(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(INDICE_NOME_UNICO)) {
                return true;
            }
        }
        return false;
    }

    private CategoriaResponse paraResposta(CategoriaFinanceira categoria) {
        return new CategoriaResponse(
                categoria.getId(),
                categoria.getNome(),
                categoria.getTipo(),
                categoria.isAtiva(),
                noFusoDeNegocio(categoria.getDataCriacao()),
                noFusoDeNegocio(categoria.getDataAtualizacao()));
    }

    private static OffsetDateTime noFusoDeNegocio(Instant instante) {
        return instante.atZone(FUSO_NEGOCIO).toOffsetDateTime();
    }
}
