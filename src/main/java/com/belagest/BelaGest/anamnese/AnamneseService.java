package com.belagest.BelaGest.anamnese;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.anamnese.dto.AnamneseCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseDetalheDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseResumoDTO;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.cliente.ClienteRepository;

/**
 * Fichas finalizadas são imutáveis: este service só cria e consulta. Uma nova
 * ficha é sempre uma nova versão; as anteriores nunca são alteradas nem removidas.
 * Não registra logs: respostas de anamnese são dados de saúde.
 */
@Service
public class AnamneseService {

    private static final int TAMANHO_MAXIMO_AVISO_PRIVACIDADE = 30;
    private static final int TAMANHO_MAXIMO_CODIGO_PERGUNTA = 60;
    private static final int TAMANHO_MAXIMO_PERGUNTA = 255;

    private final AnamneseRepository anamneseRepository;
    private final ClienteRepository clienteRepository;
    private final UsuarioAtual usuarioAtual;

    public AnamneseService(
            AnamneseRepository anamneseRepository,
            ClienteRepository clienteRepository,
            UsuarioAtual usuarioAtual) {

        this.anamneseRepository = anamneseRepository;
        this.clienteRepository = clienteRepository;
        this.usuarioAtual = usuarioAtual;
    }

    @Transactional
    public AnamneseDetalheDTO criar(Long clienteId, AnamneseCriacaoDTO dados) {
        Long usuarioId = usuarioAtual.id();

        String versaoAviso = validar(dados);

        // O bloqueio da linha da cliente serializa criações simultâneas para ela: a segunda
        // transação só calcula a versão depois que a primeira confirma (ou desfaz) a sua.
        Cliente cliente = clienteRepository.findComBloqueioByIdAndUsuarioId(clienteId, usuarioId)
                .orElseThrow(ClienteNaoEncontradoException::new);

        int versao = anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(cliente.getId())
                .map(ultima -> ultima.getVersao() + 1)
                .orElse(1);

        // O PostgreSQL guarda microssegundos: truncar mantém a resposta idêntica ao que foi gravado
        LocalDateTime agora = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);

        Anamnese anamnese = new Anamnese();
        anamnese.setCliente(cliente);
        anamnese.setVersao(versao);
        anamnese.setDataEnvio(agora);
        anamnese.setDataConfirmacao(agora);
        anamnese.setDeclaracaoVeracidade(Boolean.TRUE);
        anamnese.setVersaoAvisoPrivacidade(versaoAviso);

        for (AnamneseItemCriacaoDTO item : dados.respostas()) {
            AnamneseResposta resposta = new AnamneseResposta();
            resposta.setCodigoPergunta(item.codigoPergunta().trim());
            resposta.setPergunta(item.pergunta().trim());
            resposta.setResposta(item.resposta().trim());
            resposta.setDetalhes(
                    item.detalhes() == null || item.detalhes().isBlank() ? null : item.detalhes().trim());
            anamnese.adicionarResposta(resposta);
        }

        // Ficha e respostas são gravadas em cascata, na mesma transação
        return paraDetalhe(anamneseRepository.save(anamnese));
    }

    @Transactional(readOnly = true)
    public List<AnamneseResumoDTO> listar(Long clienteId) {
        Long usuarioId = usuarioAtual.id();

        // Sem esta verificação, cliente alheia e cliente sem fichas seriam indistinguíveis
        Cliente cliente = clienteRepository.findByIdAndUsuarioId(clienteId, usuarioId)
                .orElseThrow(ClienteNaoEncontradoException::new);

        return anamneseRepository.findByClienteIdOrderByVersaoDesc(cliente.getId()).stream()
                .map(this::paraResumo)
                .toList();
    }

    @Transactional(readOnly = true)
    public AnamneseDetalheDTO buscarPorVersao(Long clienteId, Integer versao) {
        Long usuarioId = usuarioAtual.id();

        return anamneseRepository
                .findByClienteIdAndVersaoAndClienteUsuarioId(clienteId, versao, usuarioId)
                .map(this::paraDetalhe)
                .orElseThrow(AnamneseNaoEncontradaException::new);
    }

    // Defesa em profundidade: as mesmas regras do DTO valem para quem chamar o service direto
    private String validar(AnamneseCriacaoDTO dados) {
        if (!Boolean.TRUE.equals(dados.declaracaoVeracidade())) {
            throw new AnamneseInvalidaException("É necessário confirmar a declaração de veracidade.");
        }

        String aviso = dados.versaoAvisoPrivacidade() == null ? "" : dados.versaoAvisoPrivacidade().trim();
        if (aviso.isEmpty() || aviso.length() > TAMANHO_MAXIMO_AVISO_PRIVACIDADE) {
            throw new AnamneseInvalidaException("Versão do aviso de privacidade inválida.");
        }

        if (dados.respostas() == null || dados.respostas().isEmpty()) {
            throw new AnamneseInvalidaException("Informe ao menos uma resposta.");
        }

        Set<String> codigos = new HashSet<>();
        for (AnamneseItemCriacaoDTO item : dados.respostas()) {
            if (item == null
                    || isBlank(item.codigoPergunta())
                    || isBlank(item.pergunta())
                    || isBlank(item.resposta())
                    || item.codigoPergunta().trim().length() > TAMANHO_MAXIMO_CODIGO_PERGUNTA
                    || item.pergunta().trim().length() > TAMANHO_MAXIMO_PERGUNTA) {
                throw new AnamneseInvalidaException("Resposta inválida.");
            }
            if (!codigos.add(item.codigoPergunta().trim())) {
                throw new AnamneseInvalidaException("Há perguntas respondidas mais de uma vez.");
            }
        }

        return aviso;
    }

    private static boolean isBlank(String valor) {
        return valor == null || valor.isBlank();
    }

    private AnamneseResumoDTO paraResumo(Anamnese anamnese) {
        return new AnamneseResumoDTO(
                anamnese.getId(),
                anamnese.getVersao(),
                anamnese.getDataEnvio(),
                anamnese.getDataConfirmacao(),
                anamnese.getVersaoAvisoPrivacidade());
    }

    private AnamneseDetalheDTO paraDetalhe(Anamnese anamnese) {
        List<AnamneseItemDTO> respostas = anamnese.getRespostas().stream()
                .map(r -> new AnamneseItemDTO(
                        r.getCodigoPergunta(), r.getPergunta(), r.getResposta(), r.getDetalhes()))
                .toList();

        return new AnamneseDetalheDTO(
                anamnese.getId(),
                anamnese.getCliente().getId(),
                anamnese.getVersao(),
                anamnese.getDataEnvio(),
                anamnese.getDataCriacao(),
                anamnese.getDeclaracaoVeracidade(),
                anamnese.getDataConfirmacao(),
                anamnese.getVersaoAvisoPrivacidade(),
                respostas);
    }
}
