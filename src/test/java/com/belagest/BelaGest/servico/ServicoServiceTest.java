package com.belagest.BelaGest.servico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.belagest.BelaGest.agendamento.AgendaBloqueio;
import com.belagest.BelaGest.agendamento.AgendamentoServicoSincronizador;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.servico.dto.ServicoRequest;
import com.belagest.BelaGest.servico.dto.ServicoResponse;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@ExtendWith(MockitoExtension.class)
class ServicoServiceTest {

	private static final Long USUARIA_ID = 7L;
	private static final Long OUTRA_USUARIA_ID = 8L;
	private static final Long SERVICO_ID = 42L;

	@Mock
	private ServicoRepository servicoRepository;

	@Mock
	private UsuarioRepository usuarioRepository;

	@Mock
	private UsuarioAtual usuarioAtual;

	@Mock
	private AgendaBloqueio agendaBloqueio;

	@Mock
	private AgendamentoServicoSincronizador sincronizador;

	private ServicoService service;

	@BeforeEach
	void setUp() {
		service = new ServicoService(servicoRepository, usuarioRepository, usuarioAtual, agendaBloqueio, sincronizador);
	}

	private Servico servicoExistente(boolean ativo) {
		Servico servico = new Servico();
		servico.setId(SERVICO_ID);
		servico.setNome("Limpeza de pele");
		servico.setDescricao("Profunda");
		servico.setPreco(new BigDecimal("150.00"));
		servico.setDuracaoMinutos(60);
		servico.setAtivo(ativo);
		servico.setDataCriacao(LocalDateTime.of(2026, 1, 1, 10, 0));
		servico.setDataAtualizacao(LocalDateTime.of(2026, 1, 1, 10, 0));
		return servico;
	}

	private void usuariaAutenticada() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
	}

	private void servicoDaUsuaria(Servico servico) {
		usuariaAutenticada();
		when(servicoRepository.findByIdAndUsuarioId(SERVICO_ID, USUARIA_ID)).thenReturn(Optional.of(servico));
	}

	@Test
	void criaServicoAtivoVinculadoAUsuariaAutenticada() {
		Usuario proprietaria = new Usuario();
		usuariaAutenticada();
		when(usuarioRepository.getReferenceById(USUARIA_ID)).thenReturn(proprietaria);
		when(servicoRepository.save(any(Servico.class))).thenAnswer(inv -> {
			Servico s = inv.getArgument(0);
			s.setId(SERVICO_ID);
			return s;
		});

		ServicoResponse resposta = service.criar(
				new ServicoRequest("  Massagem  ", "Relaxante", new BigDecimal("99.90"), 45));

		ArgumentCaptor<Servico> captor = ArgumentCaptor.forClass(Servico.class);
		verify(servicoRepository).save(captor.capture());
		Servico salvo = captor.getValue();
		assertThat(salvo.getUsuario()).isSameAs(proprietaria);
		assertThat(salvo.isAtivo()).isTrue();
		assertThat(salvo.getNome()).isEqualTo("Massagem");
		assertThat(salvo.getDescricao()).isEqualTo("Relaxante");
		assertThat(salvo.getPreco()).isEqualByComparingTo("99.90");
		assertThat(salvo.getDuracaoMinutos()).isEqualTo(45);

		assertThat(resposta.id()).isEqualTo(SERVICO_ID);
		assertThat(resposta.ativo()).isTrue();
	}

	@Test
	void descricaoEmBrancoViraNula() {
		usuariaAutenticada();
		when(usuarioRepository.getReferenceById(USUARIA_ID)).thenReturn(new Usuario());
		when(servicoRepository.save(any(Servico.class))).thenAnswer(inv -> inv.getArgument(0));

		ServicoResponse resposta = service.criar(new ServicoRequest("Massagem", "   ", BigDecimal.TEN, 30));

		assertThat(resposta.descricao()).isNull();
	}

	@Test
	void listagemPadraoRetornaApenasAtivosDaUsuaria() {
		usuariaAutenticada();
		when(servicoRepository.findByUsuarioIdAndAtivo(USUARIA_ID, true))
				.thenReturn(List.of(servicoExistente(true)));

		List<ServicoResponse> lista = service.listar(false);

		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).ativo()).isTrue();
		verify(servicoRepository).findByUsuarioIdAndAtivo(USUARIA_ID, true);
		verifyNoMoreInteractions(servicoRepository);
	}

	@Test
	void listagemComInativosRetornaTodosDaUsuaria() {
		usuariaAutenticada();
		Servico inativo = servicoExistente(false);
		inativo.setId(43L);
		when(servicoRepository.findByUsuarioId(USUARIA_ID))
				.thenReturn(List.of(servicoExistente(true), inativo));

		List<ServicoResponse> lista = service.listar(true);

		assertThat(lista).extracting(ServicoResponse::ativo).containsExactly(true, false);
		verify(servicoRepository).findByUsuarioId(USUARIA_ID);
		verifyNoMoreInteractions(servicoRepository);
	}

	@Test
	void buscaPorIdRetornaTodosOsCamposSemExporProprietaria() {
		servicoDaUsuaria(servicoExistente(true));

		ServicoResponse resposta = service.buscarPorId(SERVICO_ID);

		assertThat(resposta.id()).isEqualTo(SERVICO_ID);
		assertThat(resposta.nome()).isEqualTo("Limpeza de pele");
		assertThat(resposta.descricao()).isEqualTo("Profunda");
		assertThat(resposta.preco()).isEqualByComparingTo("150.00");
		assertThat(resposta.duracaoMinutos()).isEqualTo(60);
		assertThat(resposta.ativo()).isTrue();
		assertThat(resposta.dataCriacao()).isNotNull();
		assertThat(resposta.dataAtualizacao()).isNotNull();
		assertThat(ServicoResponse.class.getRecordComponents())
				.extracting(c -> c.getName())
				.noneMatch(n -> n.toLowerCase().contains("usuari"));
	}

	@Test
	void atualizaApenasDadosEditaveisPreservandoDonaEAtivacao() {
		Servico servico = servicoExistente(false);
		Usuario dona = new Usuario();
		servico.setUsuario(dona);
		LocalDateTime criacao = servico.getDataCriacao();
		servicoDaUsuaria(servico);

		ServicoResponse resposta = service.atualizar(SERVICO_ID,
				new ServicoRequest("Novo nome", null, new BigDecimal("200.00"), 90));

		verify(servicoRepository).saveAndFlush(servico);
		assertThat(servico.getNome()).isEqualTo("Novo nome");
		assertThat(servico.getDescricao()).isNull();
		assertThat(servico.getPreco()).isEqualByComparingTo("200.00");
		assertThat(servico.getDuracaoMinutos()).isEqualTo(90);
		assertThat(servico.getId()).isEqualTo(SERVICO_ID);
		assertThat(servico.getUsuario()).isSameAs(dona);
		assertThat(servico.getDataCriacao()).isEqualTo(criacao);
		assertThat(servico.isAtivo()).isFalse();
		assertThat(resposta.nome()).isEqualTo("Novo nome");
	}

	@Test
	void desativaServicoAtivoSemExclusaoFisica() {
		Servico servico = servicoExistente(true);
		servicoDaUsuaria(servico);

		service.desativar(SERVICO_ID);

		assertThat(servico.isAtivo()).isFalse();
		verify(servicoRepository).saveAndFlush(servico);
		verifyNenhumaExclusaoFisica();
	}

	@Test
	void desativacaoRepetidaEIdempotenteESemEscrita() {
		Servico servico = servicoExistente(false);
		servicoDaUsuaria(servico);

		service.desativar(SERVICO_ID);
		service.desativar(SERVICO_ID);

		assertThat(servico.isAtivo()).isFalse();
		verify(servicoRepository, never()).saveAndFlush(any());
		verify(servicoRepository, never()).save(any());
		verifyNenhumaExclusaoFisica();
	}

	@Test
	void reativaServicoInativo() {
		Servico servico = servicoExistente(false);
		servicoDaUsuaria(servico);

		ServicoResponse resposta = service.alterarAtivacao(SERVICO_ID, true);

		assertThat(servico.isAtivo()).isTrue();
		assertThat(resposta.ativo()).isTrue();
		verify(servicoRepository).saveAndFlush(servico);
	}

	@Test
	void idsInvalidosSaoNaoEncontradosSemConsultarOBanco() {
		assertThatThrownBy(() -> service.buscarPorId(null)).isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.buscarPorId(0L)).isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.buscarPorId(-5L)).isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.desativar(-1L)).isInstanceOf(ServicoNaoEncontradoException.class);

		verifyNoInteractions(servicoRepository);
	}

	@Test
	void idInexistenteOuDeOutraUsuariaGeraOMesmoNaoEncontrado() {
		usuariaAutenticada();
		when(servicoRepository.findByIdAndUsuarioId(anyLong(), org.mockito.ArgumentMatchers.eq(USUARIA_ID)))
				.thenReturn(Optional.empty());
		ServicoRequest dados = new ServicoRequest("X", null, BigDecimal.ONE, 10);

		assertThatThrownBy(() -> service.buscarPorId(SERVICO_ID))
				.isInstanceOf(ServicoNaoEncontradoException.class).hasMessage("Serviço não encontrado.");
		assertThatThrownBy(() -> service.atualizar(SERVICO_ID, dados))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.alterarAtivacao(SERVICO_ID, true))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.desativar(SERVICO_ID))
				.isInstanceOf(ServicoNaoEncontradoException.class);

		verify(servicoRepository, never()).saveAndFlush(any());
		verify(servicoRepository, never()).save(any());
	}

	@Test
	void buscaSempreUsaOIdDaUsuariaAutenticadaENuncaOutro() {
		servicoDaUsuaria(servicoExistente(true));

		service.buscarPorId(SERVICO_ID);

		verify(servicoRepository).findByIdAndUsuarioId(SERVICO_ID, USUARIA_ID);
		verify(servicoRepository, never()).findByIdAndUsuarioId(SERVICO_ID, OUTRA_USUARIA_ID);
		verify(servicoRepository, never()).findById(anyLong());
		verify(servicoRepository, never()).findAll();
	}

	private void verifyNenhumaExclusaoFisica() {
		verify(servicoRepository, never()).delete(any());
		verify(servicoRepository, never()).deleteById(anyLong());
		verify(servicoRepository, never()).deleteAll();
		verify(servicoRepository, never()).deleteAllById(any());
	}
}
