package com.belagest.BelaGest.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import com.belagest.BelaGest.anamnese.AnamneseRepository;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.cliente.dto.ClienteAtualizacaoDTO;
import com.belagest.BelaGest.cliente.dto.ClienteCadastroDTO;
import com.belagest.BelaGest.cliente.dto.ClienteRespostaDTO;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@ExtendWith(MockitoExtension.class)
class ClienteServiceTest {

	private static final Long USUARIA_ID = 7L;
	private static final Long CLIENTE_ID = 42L;

	@Mock
	private ClienteRepository clienteRepository;

	@Mock
	private UsuarioRepository usuarioRepository;

	@Mock
	private AnamneseRepository anamneseRepository;

	@Mock
	private UsuarioAtual usuarioAtual;

	private ClienteService service;

	@BeforeEach
	void setUp() {
		service = new ClienteService(clienteRepository, usuarioRepository, anamneseRepository, usuarioAtual);
	}

	private Cliente clienteExistente() {
		Cliente cliente = new Cliente();
		cliente.setId(CLIENTE_ID);
		cliente.setNome("Carla");
		cliente.setTelefone("11988887777");
		cliente.setEmail("carla@exemplo.com");
		cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
		cliente.setObservacoes("Obs");
		cliente.setDataCriacao(LocalDateTime.of(2026, 1, 1, 10, 0));
		cliente.setDataAtualizacao(LocalDateTime.of(2026, 1, 1, 10, 0));
		return cliente;
	}

	@Test
	void cadastraClienteVinculadoAUsuariaAutenticada() {
		Usuario proprietaria = new Usuario();
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(usuarioRepository.getReferenceById(USUARIA_ID)).thenReturn(proprietaria);
		when(clienteRepository.save(any(Cliente.class))).thenAnswer(inv -> {
			Cliente c = inv.getArgument(0);
			c.setId(CLIENTE_ID);
			return c;
		});

		ClienteRespostaDTO resposta = service.cadastrar(new ClienteCadastroDTO(
				"Carla", "11988887777", "carla@exemplo.com",
				LocalDate.of(1990, 5, 20), "Alergia"));

		ArgumentCaptor<Cliente> captor = ArgumentCaptor.forClass(Cliente.class);
		verify(clienteRepository).save(captor.capture());
		Cliente salvo = captor.getValue();
		assertThat(salvo.getUsuario()).isSameAs(proprietaria);
		assertThat(salvo.getNome()).isEqualTo("Carla");
		assertThat(salvo.getTelefone()).isEqualTo("11988887777");
		assertThat(salvo.getEmail()).isEqualTo("carla@exemplo.com");
		assertThat(salvo.getDataNascimento()).isEqualTo(LocalDate.of(1990, 5, 20));
		assertThat(salvo.getObservacoes()).isEqualTo("Alergia");

		assertThat(resposta.id()).isEqualTo(CLIENTE_ID);
		assertThat(resposta.nome()).isEqualTo("Carla");
	}

	@Test
	void cadastroAparaEspacosNormalizaEmailEConverteEmailVazioEmNulo() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(usuarioRepository.getReferenceById(USUARIA_ID)).thenReturn(new Usuario());
		when(clienteRepository.save(any(Cliente.class))).thenAnswer(inv -> inv.getArgument(0));

		ClienteRespostaDTO comEmail = service.cadastrar(new ClienteCadastroDTO(
				"  Carla  ", " 11988887777 ", "  Carla@Exemplo.COM ", null, null));
		ClienteRespostaDTO semEmail = service.cadastrar(new ClienteCadastroDTO(
				"Bia", "11977776666", "   ", null, null));

		assertThat(comEmail.nome()).isEqualTo("Carla");
		assertThat(comEmail.telefone()).isEqualTo("11988887777");
		assertThat(comEmail.email()).isEqualTo("carla@exemplo.com");
		assertThat(semEmail.email()).isNull();
	}

	@Test
	void listaApenasClientesDaUsuariaAutenticada() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByUsuarioId(USUARIA_ID)).thenReturn(List.of(clienteExistente()));

		List<ClienteRespostaDTO> lista = service.listar();

		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).id()).isEqualTo(CLIENTE_ID);
		verify(clienteRepository).findByUsuarioId(USUARIA_ID);
		verifyNoMoreInteractions(clienteRepository);
	}

	@Test
	void buscaClienteDaUsuariaPorIdEDono() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(clienteExistente()));

		ClienteRespostaDTO resposta = service.buscar(CLIENTE_ID);

		assertThat(resposta.id()).isEqualTo(CLIENTE_ID);
		assertThat(resposta.nome()).isEqualTo("Carla");
		assertThat(resposta.telefone()).isEqualTo("11988887777");
		assertThat(resposta.email()).isEqualTo("carla@exemplo.com");
		assertThat(resposta.dataNascimento()).isEqualTo(LocalDate.of(1990, 5, 20));
		assertThat(resposta.observacoes()).isEqualTo("Obs");
		assertThat(resposta.dataCriacao()).isNotNull();
		assertThat(resposta.dataAtualizacao()).isNotNull();
		verifyNoMoreInteractions(clienteRepository);
	}

	@Test
	void buscaLancaNaoEncontradoQuandoClienteNaoExisteOuEDeOutraUsuaria() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.buscar(CLIENTE_ID))
				.isInstanceOf(ClienteNaoEncontradoException.class);

		// Nunca consulta por id isoladamente (o que revelaria cliente de outra usuária)
		verify(clienteRepository).findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID);
		verifyNoMoreInteractions(clienteRepository);
	}

	@Test
	void atualizaDadosMantendoProprietariaEPersistindoComFlush() {
		Cliente cliente = clienteExistente();
		Usuario proprietaria = new Usuario();
		cliente.setUsuario(proprietaria);
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(cliente));

		ClienteRespostaDTO resposta = service.atualizar(CLIENTE_ID, new ClienteAtualizacaoDTO(
				" Carla Souza ", "11900001111", null, null, null));

		verify(clienteRepository).saveAndFlush(cliente);
		assertThat(cliente.getUsuario()).isSameAs(proprietaria);
		assertThat(cliente.getId()).isEqualTo(CLIENTE_ID);
		assertThat(cliente.getNome()).isEqualTo("Carla Souza");
		assertThat(cliente.getTelefone()).isEqualTo("11900001111");
		// Atualização substitui todos os campos: os opcionais não enviados são limpos
		assertThat(cliente.getEmail()).isNull();
		assertThat(cliente.getDataNascimento()).isNull();
		assertThat(cliente.getObservacoes()).isNull();
		assertThat(resposta.nome()).isEqualTo("Carla Souza");
		verifyNoInteractions(usuarioRepository);
	}

	@Test
	void atualizacaoLancaNaoEncontradoESemPersistirQuandoClienteNaoPertenceAUsuaria() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.atualizar(CLIENTE_ID,
				new ClienteAtualizacaoDTO("Carla", "11988887777", null, null, null)))
				.isInstanceOf(ClienteNaoEncontradoException.class);

		verify(clienteRepository, never()).saveAndFlush(any());
		verify(clienteRepository, never()).save(any());
	}

	@Test
	void excluiClienteDaUsuariaSemFichasDeAnamnese() {
		Cliente cliente = clienteExistente();
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(cliente));
		when(anamneseRepository.existsByClienteId(CLIENTE_ID)).thenReturn(false);

		service.excluir(CLIENTE_ID);

		verify(clienteRepository).delete(cliente);
	}

	@Test
	void exclusaoLancaConflitoESemRemoverQuandoClientePossuiAnamnese() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(clienteExistente()));
		when(anamneseRepository.existsByClienteId(CLIENTE_ID)).thenReturn(true);

		assertThatThrownBy(() -> service.excluir(CLIENTE_ID))
				.isInstanceOf(ClienteComAnamneseException.class);

		verify(clienteRepository, never()).delete(any());
		verify(clienteRepository, never()).deleteById(any());
	}

	@Test
	void exclusaoLancaNaoEncontradoESemRemoverQuandoClienteNaoPertenceAUsuaria() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.excluir(CLIENTE_ID))
				.isInstanceOf(ClienteNaoEncontradoException.class);

		verify(clienteRepository, never()).delete(any());
		verify(clienteRepository, never()).deleteById(any());
		verifyNoInteractions(anamneseRepository);
	}

	@Test
	void semUsuariaAutenticadaNenhumaOperacaoAcessaORepositorio() {
		when(usuarioAtual.id()).thenThrow(new AuthenticationCredentialsNotFoundException("x"));

		assertThatThrownBy(() -> service.listar())
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(() -> service.buscar(CLIENTE_ID))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(() -> service.excluir(CLIENTE_ID))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(() -> service.cadastrar(
				new ClienteCadastroDTO("Carla", "11988887777", null, null, null)))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);

		verifyNoInteractions(clienteRepository, usuarioRepository, anamneseRepository);
	}

}
