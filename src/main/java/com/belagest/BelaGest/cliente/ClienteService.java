package com.belagest.BelaGest.cliente;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.anamnese.AnamneseRepository;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.cliente.dto.ClienteAtualizacaoDTO;
import com.belagest.BelaGest.cliente.dto.ClienteCadastroDTO;
import com.belagest.BelaGest.cliente.dto.ClienteRespostaDTO;
import com.belagest.BelaGest.usuario.EmailNormalizador;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@Service
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final UsuarioRepository usuarioRepository;
    private final AnamneseRepository anamneseRepository;
    private final UsuarioAtual usuarioAtual;

    public ClienteService(
            ClienteRepository clienteRepository,
            UsuarioRepository usuarioRepository,
            AnamneseRepository anamneseRepository,
            UsuarioAtual usuarioAtual) {

        this.clienteRepository = clienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.anamneseRepository = anamneseRepository;
        this.usuarioAtual = usuarioAtual;
    }

    @Transactional
    public ClienteRespostaDTO cadastrar(ClienteCadastroDTO dados) {
        Usuario proprietaria = usuarioRepository.getReferenceById(usuarioAtual.id());

        Cliente cliente = new Cliente();
        cliente.setUsuario(proprietaria);
        aplicarDados(cliente, dados.nome(), dados.telefone(), dados.email(),
                dados.dataNascimento(), dados.observacoes());

        return paraResposta(clienteRepository.save(cliente));
    }

    @Transactional(readOnly = true)
    public List<ClienteRespostaDTO> listar() {
        return clienteRepository.findByUsuarioId(usuarioAtual.id()).stream()
                .map(this::paraResposta)
                .toList();
    }

    @Transactional(readOnly = true)
    public ClienteRespostaDTO buscar(Long id) {
        return paraResposta(buscarDaUsuaria(id));
    }

    @Transactional
    public ClienteRespostaDTO atualizar(Long id, ClienteAtualizacaoDTO dados) {
        Cliente cliente = buscarDaUsuaria(id);

        aplicarDados(cliente, dados.nome(), dados.telefone(), dados.email(),
                dados.dataNascimento(), dados.observacoes());

        // O flush executa o @PreUpdate, para que a resposta já traga data_atualizacao nova
        clienteRepository.saveAndFlush(cliente);

        return paraResposta(cliente);
    }

    @Transactional
    public void excluir(Long id) {
        // O mesmo bloqueio da criação de anamnese: impede que uma ficha seja criada
        // entre a verificação abaixo e a remoção da cliente.
        Cliente cliente = clienteRepository.findComBloqueioByIdAndUsuarioId(id, usuarioAtual.id())
                .orElseThrow(ClienteNaoEncontradoException::new);

        // Fichas finalizadas são imutáveis e não podem ser removidas junto com a cliente
        if (anamneseRepository.existsByClienteId(cliente.getId())) {
            throw new ClienteComAnamneseException();
        }

        clienteRepository.delete(cliente);
    }

    // Toda busca por id é restrita à usuária autenticada: cliente alheio equivale a inexistente
    private Cliente buscarDaUsuaria(Long id) {
        return clienteRepository.findByIdAndUsuarioId(id, usuarioAtual.id())
                .orElseThrow(ClienteNaoEncontradoException::new);
    }

    private void aplicarDados(
            Cliente cliente,
            String nome,
            String telefone,
            String email,
            LocalDate dataNascimento,
            String observacoes) {

        cliente.setNome(nome.trim());
        cliente.setTelefone(telefone.trim());
        cliente.setEmail(email == null || email.isBlank() ? null : EmailNormalizador.normalizar(email));
        cliente.setDataNascimento(dataNascimento);
        cliente.setObservacoes(observacoes);
    }

    private ClienteRespostaDTO paraResposta(Cliente cliente) {
        return new ClienteRespostaDTO(
                cliente.getId(),
                cliente.getNome(),
                cliente.getTelefone(),
                cliente.getEmail(),
                cliente.getDataNascimento(),
                cliente.getObservacoes(),
                cliente.getDataCriacao(),
                cliente.getDataAtualizacao());
    }
}
