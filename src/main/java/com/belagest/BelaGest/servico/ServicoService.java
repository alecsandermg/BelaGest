package com.belagest.BelaGest.servico;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.agendamento.AgendaBloqueio;
import com.belagest.BelaGest.agendamento.AgendamentoServicoSincronizador;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.servico.dto.ServicoRequest;
import com.belagest.BelaGest.servico.dto.ServicoResponse;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@Service
public class ServicoService {

    private final ServicoRepository servicoRepository;
    private final UsuarioRepository usuarioRepository;
    private final UsuarioAtual usuarioAtual;
    private final AgendaBloqueio agendaBloqueio;
    private final AgendamentoServicoSincronizador sincronizador;

    public ServicoService(
            ServicoRepository servicoRepository,
            UsuarioRepository usuarioRepository,
            UsuarioAtual usuarioAtual,
            AgendaBloqueio agendaBloqueio,
            AgendamentoServicoSincronizador sincronizador) {
        this.servicoRepository = servicoRepository;
        this.usuarioRepository = usuarioRepository;
        this.usuarioAtual = usuarioAtual;
        this.agendaBloqueio = agendaBloqueio;
        this.sincronizador = sincronizador;
    }

    @Transactional(readOnly = true)
    public List<ServicoResponse> listar(boolean incluirInativos) {
        Long usuariaId = usuarioAtual.id();
        List<Servico> servicos = incluirInativos
                ? servicoRepository.findByUsuarioId(usuariaId)
                : servicoRepository.findByUsuarioIdAndAtivo(usuariaId, true);
        return servicos.stream().map(this::paraResposta).toList();
    }

    @Transactional(readOnly = true)
    public ServicoResponse buscarPorId(Long id) {
        return paraResposta(buscarDaUsuaria(id));
    }

    @Transactional
    public ServicoResponse criar(ServicoRequest request) {
        Usuario proprietaria = usuarioRepository.getReferenceById(usuarioAtual.id());
        Servico servico = new Servico();
        servico.setUsuario(proprietaria);
        servico.setAtivo(true);
        aplicarDados(servico, request);
        return paraResposta(servicoRepository.save(servico));
    }

    @Transactional
    public ServicoResponse atualizar(Long id, ServicoRequest request) {
        // Mesmo lock da agenda usado ao criar/editar agendamentos: preço e duração não mudam
        // no meio de uma verificação de disponibilidade, e vice-versa.
        Servico servico = buscarDaUsuariaComBloqueio(id);
        BigDecimal precoAnterior = servico.getPreco();
        Integer duracaoAnterior = servico.getDuracaoMinutos();

        aplicarDados(servico, request);
        // O flush executa o @PreUpdate, para que a resposta já traga data_atualizacao nova
        servicoRepository.saveAndFlush(servico);

        boolean precoAlterado = precoAnterior.compareTo(servico.getPreco()) != 0;
        boolean duracaoAlterada = !duracaoAnterior.equals(servico.getDuracaoMinutos());
        if (precoAlterado || duracaoAlterada) {
            // Atômico com a atualização acima: um conflito de horário desfaz tudo
            sincronizador.sincronizar(usuarioAtual.id(), servico, duracaoAlterada);
        }
        return paraResposta(servico);
    }

    @Transactional
    public ServicoResponse alterarAtivacao(Long id, boolean ativo) {
        Servico servico = buscarDaUsuariaComBloqueio(id);
        // Sem mudança de estado não há escrita: a operação é idempotente
        if (servico.isAtivo() != ativo) {
            servico.setAtivo(ativo);
            servicoRepository.saveAndFlush(servico);
        }
        return paraResposta(servico);
    }

    /** Exclusão lógica: o serviço é preservado para o histórico. */
    @Transactional
    public void desativar(Long id) {
        alterarAtivacao(id, false);
    }

    // Toda busca por id é restrita à usuária autenticada: serviço alheio equivale a inexistente
    private Servico buscarDaUsuaria(Long id) {
        if (id == null || id <= 0) {
            throw new ServicoNaoEncontradoException();
        }
        return servicoRepository.findByIdAndUsuarioId(id, usuarioAtual.id())
                .orElseThrow(ServicoNaoEncontradoException::new);
    }

    // Alterações adquirem primeiro o lock da agenda da usuária (ordem única de aquisição)
    private Servico buscarDaUsuariaComBloqueio(Long id) {
        if (id == null || id <= 0) {
            throw new ServicoNaoEncontradoException();
        }
        Long usuarioId = usuarioAtual.id();
        agendaBloqueio.bloquear(usuarioId);
        return servicoRepository.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(ServicoNaoEncontradoException::new);
    }

    private void aplicarDados(Servico servico, ServicoRequest request) {
        servico.setNome(request.nome().trim());
        servico.setDescricao(request.descricao() == null || request.descricao().isBlank()
                ? null
                : request.descricao());
        servico.setPreco(request.preco());
        servico.setDuracaoMinutos(request.duracaoMinutos());
    }

    private ServicoResponse paraResposta(Servico servico) {
        return new ServicoResponse(
                servico.getId(),
                servico.getNome(),
                servico.getDescricao(),
                servico.getPreco(),
                servico.getDuracaoMinutos(),
                servico.isAtivo(),
                servico.getDataCriacao(),
                servico.getDataAtualizacao());
    }
}
