package com.belagest.BelaGest.servico;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public ServicoService(
            ServicoRepository servicoRepository,
            UsuarioRepository usuarioRepository,
            UsuarioAtual usuarioAtual) {
        this.servicoRepository = servicoRepository;
        this.usuarioRepository = usuarioRepository;
        this.usuarioAtual = usuarioAtual;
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
        Servico servico = buscarDaUsuaria(id);
        aplicarDados(servico, request);
        // O flush executa o @PreUpdate, para que a resposta já traga data_atualizacao nova
        servicoRepository.saveAndFlush(servico);
        return paraResposta(servico);
    }

    @Transactional
    public ServicoResponse alterarAtivacao(Long id, boolean ativo) {
        Servico servico = buscarDaUsuaria(id);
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
