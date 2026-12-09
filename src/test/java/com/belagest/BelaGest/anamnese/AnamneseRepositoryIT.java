package com.belagest.BelaGest.anamnese;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

import jakarta.persistence.EntityManager;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class AnamneseRepositoryIT {

	@Autowired
	private AnamneseRepository anamneseRepository;

	@Autowired
	private AnamneseRespostaRepository respostaRepository;

	@Autowired
	private ClienteRepository clienteRepository;

	@Autowired
	private UsuarioRepository usuarioRepository;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private Usuario ana;
	private Usuario bia;
	private Cliente carla;
	private Cliente debora;

	// Outros ITs executam "DELETE FROM usuario/cliente"; as anamneses precisam sair antes (FK)
	@BeforeEach
	void prepararDados() {
		limpar();
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
		carla = criarCliente(ana, "Carla");
		debora = criarCliente(ana, "Débora");
	}

	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM anamnese_resposta");
		jdbc.update("DELETE FROM anamnese");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	private Usuario criarUsuario(String email) {
		Usuario usuario = new Usuario();
		usuario.setNome("Usuária");
		usuario.setEmail(email);
		usuario.setSenhaHash("hash");
		return usuarioRepository.save(usuario);
	}

	private Cliente criarCliente(Usuario dona, String nome) {
		Cliente cliente = new Cliente();
		cliente.setUsuario(dona);
		cliente.setNome(nome);
		cliente.setTelefone("11999990000");
		return clienteRepository.save(cliente);
	}

	private Anamnese novaAnamnese(Cliente cliente, int versao) {
		Anamnese anamnese = new Anamnese();
		anamnese.setCliente(cliente);
		anamnese.setVersao(versao);
		anamnese.setDataEnvio(LocalDateTime.of(2026, 12, 1, 10, 0));
		anamnese.setDeclaracaoVeracidade(true);
		anamnese.setDataConfirmacao(LocalDateTime.of(2026, 12, 1, 10, 5));
		anamnese.setVersaoAvisoPrivacidade("2026-01");
		return anamnese;
	}

	private AnamneseResposta novaResposta(String codigo) {
		AnamneseResposta resposta = new AnamneseResposta();
		resposta.setCodigoPergunta(codigo);
		resposta.setPergunta("Pergunta " + codigo);
		resposta.setResposta("Sim");
		return resposta;
	}

	private Anamnese salvarComRespostas(Cliente cliente, int versao, String... codigos) {
		Anamnese anamnese = novaAnamnese(cliente, versao);
		for (String codigo : codigos) {
			anamnese.adicionarResposta(novaResposta(codigo));
		}
		return anamneseRepository.save(anamnese);
	}

	private long contar(String tabela) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Long.class);
	}

	private <T> T emTransacao(Supplier<T> acao) {
		return new TransactionTemplate(transactionManager).execute(status -> acao.get());
	}

	// ---------- Persistência ----------

	@Test
	void persisteAnamneseComTodosOsCamposEPreencheDataCriacao() {
		Anamnese salva = anamneseRepository.save(novaAnamnese(carla, 1));

		assertThat(salva.getId()).isPositive();
		var linha = jdbc.queryForMap("SELECT * FROM anamnese WHERE id = ?", salva.getId());
		assertThat(linha.get("cliente_id")).isEqualTo(carla.getId());
		assertThat(linha.get("versao")).isEqualTo(1);
		assertThat(linha.get("declaracao_veracidade")).isEqualTo(true);
		assertThat(linha.get("versao_aviso_privacidade")).isEqualTo("2026-01");
		assertThat(linha.get("data_envio")).isNotNull();
		assertThat(linha.get("data_confirmacao")).isNotNull();
		assertThat(linha.get("data_criacao")).isNotNull();
	}

	@Test
	void persisteRespostasEmCascataComTodosOsCampos() {
		Anamnese anamnese = novaAnamnese(carla, 1);
		AnamneseResposta comDetalhes = novaResposta("ALERGIA");
		comDetalhes.setPergunta("Possui alguma alergia?");
		comDetalhes.setResposta("Sim");
		comDetalhes.setDetalhes("Alergia a amônia");
		anamnese.adicionarResposta(comDetalhes);
		anamnese.adicionarResposta(novaResposta("GESTANTE"));

		Anamnese salva = anamneseRepository.save(anamnese);

		assertThat(contar("anamnese_resposta")).isEqualTo(2);
		List<AnamneseResposta> respostas = respostaRepository.findByAnamneseIdOrderByIdAsc(salva.getId());
		assertThat(respostas).extracting(AnamneseResposta::getCodigoPergunta)
				.containsExactly("ALERGIA", "GESTANTE");
		assertThat(respostas.get(0).getPergunta()).isEqualTo("Possui alguma alergia?");
		assertThat(respostas.get(0).getResposta()).isEqualTo("Sim");
		assertThat(respostas.get(0).getDetalhes()).isEqualTo("Alergia a amônia");
		assertThat(respostas.get(1).getDetalhes()).isNull();
	}

	@Test
	void persisteRespostaIsoladaDeAnamneseExistente() {
		Anamnese anamnese = anamneseRepository.save(novaAnamnese(carla, 1));
		AnamneseResposta resposta = novaResposta("ALERGIA");
		resposta.setAnamnese(anamnese);

		AnamneseResposta salva = respostaRepository.save(resposta);

		assertThat(salva.getId()).isPositive();
		assertThat(jdbc.queryForObject("SELECT anamnese_id FROM anamnese_resposta WHERE id = ?",
				Long.class, salva.getId())).isEqualTo(anamnese.getId());
	}

	// ---------- Relacionamentos ----------

	@Test
	void anamnesePertenceAUmaClienteEPossuiVariasRespostas() {
		Long id = salvarComRespostas(carla, 1, "ALERGIA", "GESTANTE", "MEDICAMENTO").getId();

		emTransacao(() -> {
			Anamnese lida = anamneseRepository.findByIdAndClienteUsuarioId(id, ana.getId()).orElseThrow();

			assertThat(lida.getCliente().getId()).isEqualTo(carla.getId());
			assertThat(lida.getRespostas()).extracting(AnamneseResposta::getCodigoPergunta)
					.containsExactly("ALERGIA", "GESTANTE", "MEDICAMENTO");
			// cada resposta pertence a uma única anamnese
			assertThat(lida.getRespostas()).allSatisfy(r -> assertThat(r.getAnamnese()).isSameAs(lida));
			return null;
		});
	}

	@Test
	void clientePossuiVariasAnamnesesOrdenadasPorVersao() {
		salvarComRespostas(carla, 1, "ALERGIA");
		salvarComRespostas(carla, 2, "ALERGIA");
		salvarComRespostas(debora, 1, "ALERGIA");

		assertThat(anamneseRepository.findByClienteIdOrderByVersaoDesc(carla.getId()))
				.extracting(Anamnese::getVersao).containsExactly(2, 1);
		assertThat(anamneseRepository.findByClienteIdOrderByVersaoDesc(debora.getId())).hasSize(1);
		assertThat(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(carla.getId()))
				.get().extracting(Anamnese::getVersao).isEqualTo(2);
		assertThat(anamneseRepository.findFirstByClienteIdOrderByVersaoDesc(-1L)).isEmpty();
	}

	@Test
	void consultaPorIdRespeitaAUsuariaProprietariaDaCliente() {
		Long id = salvarComRespostas(carla, 1, "ALERGIA").getId();

		assertThat(anamneseRepository.findByIdAndClienteUsuarioId(id, ana.getId())).isPresent();
		assertThat(anamneseRepository.findByIdAndClienteUsuarioId(id, bia.getId())).isEmpty();
	}

	// ---------- Restrições UNIQUE ----------

	@Test
	void rejeitaMesmaVersaoParaAMesmaCliente() {
		anamneseRepository.save(novaAnamnese(carla, 1));

		assertThatThrownBy(() -> anamneseRepository.save(novaAnamnese(carla, 1)))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(contar("anamnese")).isEqualTo(1);
	}

	@Test
	void permiteMesmaVersaoParaClientesDiferentesEVersoesDiferentesParaAMesmaCliente() {
		anamneseRepository.save(novaAnamnese(carla, 1));
		anamneseRepository.save(novaAnamnese(debora, 1));
		anamneseRepository.save(novaAnamnese(carla, 2));

		assertThat(contar("anamnese")).isEqualTo(3);
	}

	@Test
	void rejeitaMesmoCodigoDePerguntaNaMesmaAnamnese() {
		Anamnese anamnese = novaAnamnese(carla, 1);
		anamnese.adicionarResposta(novaResposta("ALERGIA"));
		anamnese.adicionarResposta(novaResposta("ALERGIA"));

		assertThatThrownBy(() -> anamneseRepository.save(anamnese))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(contar("anamnese")).isZero();
		assertThat(contar("anamnese_resposta")).isZero();
	}

	@Test
	void rejeitaCodigoRepetidoAoGravarRespostaIsoladaEPermiteEmOutraAnamnese() {
		Anamnese primeira = salvarComRespostas(carla, 1, "ALERGIA");
		Anamnese segunda = salvarComRespostas(carla, 2, "ALERGIA");

		AnamneseResposta repetida = novaResposta("ALERGIA");
		repetida.setAnamnese(primeira);

		assertThatThrownBy(() -> respostaRepository.save(repetida))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(segunda.getId()).isNotEqualTo(primeira.getId());
		assertThat(contar("anamnese_resposta")).isEqualTo(2);
	}

	// ---------- Campos obrigatórios ----------

	@Test
	void rejeitaAnamneseSemCamposObrigatorios() {
		List<Consumer<Anamnese>> remocoes = List.of(
				a -> a.setCliente(null),
				a -> a.setVersao(null),
				a -> a.setDataEnvio(null),
				a -> a.setDeclaracaoVeracidade(null),
				a -> a.setDataConfirmacao(null),
				a -> a.setVersaoAvisoPrivacidade(null));

		for (Consumer<Anamnese> remocao : remocoes) {
			Anamnese anamnese = novaAnamnese(carla, 1);
			remocao.accept(anamnese);

			assertThatThrownBy(() -> anamneseRepository.save(anamnese))
					.isInstanceOf(DataIntegrityViolationException.class);
		}
		assertThat(contar("anamnese")).isZero();
	}

	@Test
	void rejeitaRespostaSemCamposObrigatoriosEAceitaSemDetalhes() {
		Anamnese anamnese = anamneseRepository.save(novaAnamnese(carla, 1));

		List<Consumer<AnamneseResposta>> remocoes = List.of(
				r -> r.setAnamnese(null),
				r -> r.setCodigoPergunta(null),
				r -> r.setPergunta(null),
				r -> r.setResposta(null));

		for (Consumer<AnamneseResposta> remocao : remocoes) {
			AnamneseResposta resposta = novaResposta("ALERGIA");
			resposta.setAnamnese(anamnese);
			remocao.accept(resposta);

			assertThatThrownBy(() -> respostaRepository.save(resposta))
					.isInstanceOf(DataIntegrityViolationException.class);
		}
		assertThat(contar("anamnese_resposta")).isZero();

		AnamneseResposta semDetalhes = novaResposta("ALERGIA");
		semDetalhes.setAnamnese(anamnese);
		respostaRepository.save(semDetalhes);
		assertThat(contar("anamnese_resposta")).isEqualTo(1);
	}

	@Test
	void bancoRejeitaChavesEstrangeirasInexistentesENulas() {
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO anamnese (cliente_id, versao, data_envio, declaracao_veracidade,
				data_confirmacao, versao_aviso_privacidade)
				VALUES (-1, 1, now(), true, now(), 'v1')"""))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO anamnese_resposta (anamnese_id, codigo_pergunta, pergunta, resposta)
				VALUES (-1, 'X', 'P', 'R')"""))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO anamnese_resposta (anamnese_id, codigo_pergunta, pergunta, resposta)
				VALUES (NULL, 'X', 'P', 'R')"""))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	// ---------- Imutabilidade do histórico ----------

	@Test
	void alteracoesEmFichaFinalizadaNaoSaoPersistidas() {
		Long id = salvarComRespostas(carla, 1, "ALERGIA").getId();

		emTransacao(() -> {
			Anamnese lida = anamneseRepository.findByIdAndClienteUsuarioId(id, ana.getId()).orElseThrow();
			lida.setVersaoAvisoPrivacidade("adulterada");
			lida.setDeclaracaoVeracidade(false);
			lida.getRespostas().get(0).setResposta("Não");
			entityManager.flush();
			return null;
		});

		assertThat(jdbc.queryForObject("SELECT versao_aviso_privacidade FROM anamnese WHERE id = ?",
				String.class, id)).isEqualTo("2026-01");
		assertThat(jdbc.queryForObject("SELECT declaracao_veracidade FROM anamnese WHERE id = ?",
				Boolean.class, id)).isTrue();
		assertThat(jdbc.queryForObject("SELECT resposta FROM anamnese_resposta WHERE anamnese_id = ?",
				String.class, id)).isEqualTo("Sim");
	}

	@Test
	void repositoriosNaoExpoemOperacoesDeAtualizacaoOuExclusao() {
		for (Class<?> repositorio : new Class<?>[] { AnamneseRepository.class, AnamneseRespostaRepository.class }) {
			assertThat(Arrays.stream(repositorio.getMethods()).map(Method::getName))
					.noneMatch(nome -> nome.startsWith("delete") || nome.startsWith("remove"));
		}
	}

	@Test
	void clienteComAnamneseNaoPodeSerExcluidaDiretamenteNoBanco() {
		salvarComRespostas(carla, 1, "ALERGIA");

		assertThatThrownBy(() -> jdbc.update("DELETE FROM cliente WHERE id = ?", carla.getId()))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update("DELETE FROM anamnese"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

}
