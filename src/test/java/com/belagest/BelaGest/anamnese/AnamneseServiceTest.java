package com.belagest.BelaGest.anamnese;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.anamnese.dto.AnamneseCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseDetalheDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseResumoDTO;
import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.cliente.ClienteRepository;

@ExtendWith(MockitoExtension.class)
class AnamneseServiceTest {

	private static final Long USUARIA_ID = 7L;
	private static final Long CLIENTE_ID = 42L;

	@Mock
	private AnamneseRepository anamneseRepository;

	@Mock
	private ClienteRepository clienteRepository;

	@Mock
	private UsuarioAtual usuarioAtual;

	private AnamneseService service;

	@BeforeEach
	void setUp() {
		service = new AnamneseService(anamneseRepository, clienteRepository, usuarioAtual);
	}

	private Cliente cliente() {
		Cliente cliente = new Cliente();
		cliente.setId(CLIENTE_ID);
		return cliente;
	}

	private static AnamneseItemCriacaoDTO item(String codigo) {
		return new AnamneseItemCriacaoDTO(codigo, "Pergunta " + codigo, "Sim", null);
	}

	private static AnamneseCriacaoDTO dados(Boolean declaracao, String aviso, AnamneseItemCriacaoDTO... itens) {
		return new AnamneseCriacaoDTO(declaracao, aviso, new ArrayList<>(Arrays.asList(itens)));
	}

	private static AnamneseCriacaoDTO dadosValidos() {
		return dados(true, "2026-01", item("ALERGIA"), item("GESTANTE"));
	}

	private Anamnese fichaExistente(int versao) {
		Anamnese anamnese = new Anamnese();
		anamnese.setId(100L + versao);
		anamnese.setCliente(cliente());
		anamnese.setVersao(versao);
		anamnese.setDataEnvio(LocalDateTime.of(2026, 1, 1, 10, 0));
		anamnese.setDataConfirmacao(LocalDateTime.of(2026, 1, 1, 10, 0));
		anamnese.setVersaoAvisoPrivacidade("2026-01");
		return anamnese;
	}

	private void stubClienteDaUsuaria() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(cliente()));
		when(anamneseRepository.save(any(Anamnese.class))).thenAnswer(inv -> {
			Anamnese a = inv.getArgument(0);
			a.setId(1L);
			return a;
		});
	}

	// ---------- Criação ----------

	@Test
	void primeiraFichaDaClienteRecebeVersao1() {
		stubClienteDaUsuaria();
		when(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(CLIENTE_ID)).thenReturn(Optional.empty());

		AnamneseDetalheDTO resposta = service.criar(CLIENTE_ID, dadosValidos());

		assertThat(resposta.versao()).isEqualTo(1);
		assertThat(resposta.clienteId()).isEqualTo(CLIENTE_ID);
	}

	@Test
	void novaFichaRecebeAUltimaVersaoMaisUm() {
		stubClienteDaUsuaria();
		when(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(CLIENTE_ID))
				.thenReturn(Optional.of(fichaExistente(4)));

		AnamneseDetalheDTO resposta = service.criar(CLIENTE_ID, dadosValidos());

		assertThat(resposta.versao()).isEqualTo(5);
	}

	@Test
	void criaFichaComRespostasDatasEDeclaracaoRegistradasPeloServidor() {
		stubClienteDaUsuaria();
		when(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(CLIENTE_ID)).thenReturn(Optional.empty());
		AnamneseCriacaoDTO entrada = dados(true, "  2026-01  ",
				new AnamneseItemCriacaoDTO(" ALERGIA ", " Possui alergia? ", " Sim ", "  Amônia  "),
				new AnamneseItemCriacaoDTO("GESTANTE", "Gestante?", "Não", "   "));
		LocalDateTime antes = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);

		AnamneseDetalheDTO resposta = service.criar(CLIENTE_ID, entrada);

		LocalDateTime depois = LocalDateTime.now();
		ArgumentCaptor<Anamnese> captor = ArgumentCaptor.forClass(Anamnese.class);
		verify(anamneseRepository).save(captor.capture());
		Anamnese salva = captor.getValue();

		assertThat(salva.getCliente().getId()).isEqualTo(CLIENTE_ID);
		assertThat(salva.getVersaoAvisoPrivacidade()).isEqualTo("2026-01");
		assertThat(salva.getDeclaracaoVeracidade()).isTrue();
		assertThat(salva.getDataEnvio()).isBetween(antes, depois);
		assertThat(salva.getDataConfirmacao()).isBetween(antes, depois);
		assertThat(salva.getRespostas()).hasSize(2);
		assertThat(salva.getRespostas()).allSatisfy(r -> assertThat(r.getAnamnese()).isSameAs(salva));
		assertThat(salva.getRespostas().get(0).getCodigoPergunta()).isEqualTo("ALERGIA");
		assertThat(salva.getRespostas().get(0).getPergunta()).isEqualTo("Possui alergia?");
		assertThat(salva.getRespostas().get(0).getResposta()).isEqualTo("Sim");
		assertThat(salva.getRespostas().get(0).getDetalhes()).isEqualTo("Amônia");
		assertThat(salva.getRespostas().get(1).getDetalhes()).isNull();

		assertThat(resposta.respostas()).hasSize(2);
		assertThat(resposta.id()).isEqualTo(1L);
		assertThat(resposta.versaoAvisoPrivacidade()).isEqualTo("2026-01");
	}

	@Test
	void usaOBloqueioDaClienteDaUsuariaAutenticadaParaGerarAVersao() {
		stubClienteDaUsuaria();
		when(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(CLIENTE_ID)).thenReturn(Optional.empty());

		service.criar(CLIENTE_ID, dadosValidos());

		verify(clienteRepository).findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID);
		verifyNoMoreInteractions(clienteRepository);
	}

	@Test
	void naoCriaFichaQuandoClienteNaoExisteOuEDeOutraUsuaria() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dadosValidos()))
				.isInstanceOf(ClienteNaoEncontradoException.class);

		verifyNoInteractions(anamneseRepository);
	}

	@Test
	void rejeitaFichaSemDeclaracaoDeVeracidadeConfirmada() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);

		for (Boolean declaracao : new Boolean[] { false, null }) {
			assertThatThrownBy(() -> service.criar(CLIENTE_ID,
					dados(declaracao, "2026-01", item("ALERGIA"))))
					.isInstanceOf(AnamneseInvalidaException.class)
					.hasMessageContaining("declaração de veracidade");
		}
		verifyNoInteractions(clienteRepository, anamneseRepository);
	}

	@Test
	void rejeitaVersaoDeAvisoDePrivacidadeAusenteOuMuitoLonga() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);

		for (String aviso : new String[] { null, "", "   ", "v".repeat(31) }) {
			assertThatThrownBy(() -> service.criar(CLIENTE_ID, dados(true, aviso, item("ALERGIA"))))
					.isInstanceOf(AnamneseInvalidaException.class)
					.hasMessageContaining("aviso de privacidade");
		}
		verifyNoInteractions(clienteRepository, anamneseRepository);
	}

	@Test
	void rejeitaFichaSemRespostasOuComRespostaInvalidaOuRepetida() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);

		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dados(true, "2026-01")))
				.isInstanceOf(AnamneseInvalidaException.class);
		assertThatThrownBy(() -> service.criar(CLIENTE_ID, new AnamneseCriacaoDTO(true, "2026-01", null)))
				.isInstanceOf(AnamneseInvalidaException.class);
		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dados(true, "2026-01",
				new AnamneseItemCriacaoDTO("ALERGIA", "P", "  ", null))))
				.isInstanceOf(AnamneseInvalidaException.class);
		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dados(true, "2026-01",
				new AnamneseItemCriacaoDTO("A".repeat(61), "P", "Sim", null))))
				.isInstanceOf(AnamneseInvalidaException.class);
		assertThatThrownBy(() -> service.criar(CLIENTE_ID,
				dados(true, "2026-01", item("ALERGIA"), item(" ALERGIA "))))
				.isInstanceOf(AnamneseInvalidaException.class)
				.hasMessageNotContaining("ALERGIA");

		verifyNoInteractions(clienteRepository, anamneseRepository);
	}

	@Test
	void falhaAoGravarPropagaOErroSemOutrasEscritas() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findComBloqueioByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID))
				.thenReturn(Optional.of(cliente()));
		when(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(CLIENTE_ID)).thenReturn(Optional.empty());
		when(anamneseRepository.save(any(Anamnese.class)))
				.thenThrow(new DataIntegrityViolationException("falha"));

		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dadosValidos()))
				.isInstanceOf(DataIntegrityViolationException.class);

		verify(anamneseRepository).save(any(Anamnese.class));
		verify(anamneseRepository, never()).findByClienteIdOrderByVersaoDesc(any());
	}

	// ---------- Listagem ----------

	@Test
	void listaHistoricoDaClienteDaUsuariaSemExporRespostas() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID)).thenReturn(Optional.of(cliente()));
		when(anamneseRepository.findByClienteIdOrderByVersaoDesc(CLIENTE_ID))
				.thenReturn(List.of(fichaExistente(2), fichaExistente(1)));

		List<AnamneseResumoDTO> historico = service.listar(CLIENTE_ID);

		assertThat(historico).extracting(AnamneseResumoDTO::versao).containsExactly(2, 1);
		assertThat(historico.get(0).versaoAvisoPrivacidade()).isEqualTo("2026-01");
	}

	@Test
	void listagemDeClienteAlheiaLancaNaoEncontradoSemConsultarFichas() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(clienteRepository.findByIdAndUsuarioId(CLIENTE_ID, USUARIA_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.listar(CLIENTE_ID))
				.isInstanceOf(ClienteNaoEncontradoException.class);

		verifyNoInteractions(anamneseRepository);
	}

	// ---------- Consulta por versão ----------

	@Test
	void consultaVersaoEspecificaFiltrandoPelaUsuariaAutenticada() {
		Anamnese ficha = fichaExistente(3);
		AnamneseResposta resposta = new AnamneseResposta();
		resposta.setCodigoPergunta("ALERGIA");
		resposta.setPergunta("P");
		resposta.setResposta("Sim");
		ficha.adicionarResposta(resposta);
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(anamneseRepository.findByClienteIdAndVersaoAndClienteUsuarioId(CLIENTE_ID, 3, USUARIA_ID))
				.thenReturn(Optional.of(ficha));

		AnamneseDetalheDTO detalhe = service.buscarPorVersao(CLIENTE_ID, 3);

		assertThat(detalhe.versao()).isEqualTo(3);
		assertThat(detalhe.respostas()).hasSize(1);
		assertThat(detalhe.respostas().get(0).codigoPergunta()).isEqualTo("ALERGIA");
		verifyNoMoreInteractions(anamneseRepository);
		verifyNoInteractions(clienteRepository);
	}

	@Test
	void consultaDeVersaoInexistenteOuDeOutraUsuariaLancaNaoEncontrada() {
		when(usuarioAtual.id()).thenReturn(USUARIA_ID);
		when(anamneseRepository.findByClienteIdAndVersaoAndClienteUsuarioId(CLIENTE_ID, 9, USUARIA_ID))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.buscarPorVersao(CLIENTE_ID, 9))
				.isInstanceOf(AnamneseNaoEncontradaException.class);
	}

	// ---------- Autenticação e imutabilidade ----------

	@Test
	void semUsuariaAutenticadaNenhumaOperacaoAcessaOsRepositorios() {
		when(usuarioAtual.id()).thenThrow(new AuthenticationCredentialsNotFoundException("x"));

		assertThatThrownBy(() -> service.criar(CLIENTE_ID, dadosValidos()))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(() -> service.listar(CLIENTE_ID))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(() -> service.buscarPorVersao(CLIENTE_ID, 1))
				.isInstanceOf(AuthenticationCredentialsNotFoundException.class);

		verifyNoInteractions(clienteRepository, anamneseRepository);
	}

	@Test
	void serviceNaoExpoeAtualizacaoNemExclusaoECriacaoETransacional() throws NoSuchMethodException {
		assertThat(Arrays.stream(AnamneseService.class.getDeclaredMethods())
				.filter(m -> Modifier.isPublic(m.getModifiers()))
				.map(Method::getName))
				.containsExactlyInAnyOrder("criar", "listar", "buscarPorVersao");

		Method criar = AnamneseService.class.getMethod("criar", Long.class, AnamneseCriacaoDTO.class);
		Transactional transacional = criar.getAnnotation(Transactional.class);
		assertThat(transacional).isNotNull();
		assertThat(transacional.readOnly()).isFalse();
	}

}
