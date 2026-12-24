package com.belagest.BelaGest.servico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class ServicoRepositoryIT {

	@Autowired
	private ServicoRepository servicoRepository;

	@Autowired
	private UsuarioRepository usuarioRepository;

	@Autowired
	private JdbcTemplate jdbc;

	private Usuario ana;
	private Usuario bia;

	@BeforeEach
	void prepararDados() {
		limpar();
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
	}

	// Outros ITs executam "DELETE FROM usuario"; os servicos precisam sair antes (FK)
	@AfterEach
	void limpar() {
		jdbc.update("DELETE FROM servico");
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

	private Servico criarServico(Usuario dona, String nome, boolean ativo) {
		Servico servico = new Servico();
		servico.setUsuario(dona);
		servico.setNome(nome);
		servico.setPreco(new BigDecimal("80.00"));
		servico.setDuracaoMinutos(60);
		servico.setAtivo(ativo);
		return servicoRepository.save(servico);
	}

	@Test
	void persisteTodosOsCamposEPreencheDatas() {
		Servico servico = new Servico();
		servico.setUsuario(ana);
		servico.setNome("Limpeza de pele");
		servico.setDescricao("Limpeza profunda");
		servico.setPreco(new BigDecimal("150.50"));
		servico.setDuracaoMinutos(90);

		Servico salvo = servicoRepository.save(servico);

		Servico lido = servicoRepository.findByIdAndUsuarioId(salvo.getId(), ana.getId()).orElseThrow();
		assertThat(lido.getNome()).isEqualTo("Limpeza de pele");
		assertThat(lido.getDescricao()).isEqualTo("Limpeza profunda");
		assertThat(lido.getPreco()).isEqualByComparingTo("150.50");
		assertThat(lido.getDuracaoMinutos()).isEqualTo(90);
		assertThat(lido.isAtivo()).isTrue();
		assertThat(lido.getDataCriacao()).isNotNull();
		assertThat(lido.getDataAtualizacao()).isNotNull();
	}

	@Test
	void listaApenasServicosDaUsuariaProprietaria() {
		criarServico(ana, "Serviço 1 da Ana", true);
		criarServico(ana, "Serviço 2 da Ana", true);
		criarServico(bia, "Serviço da Bia", true);

		assertThat(servicoRepository.findByUsuarioId(ana.getId()))
				.extracting(Servico::getNome)
				.containsExactlyInAnyOrder("Serviço 1 da Ana", "Serviço 2 da Ana");
		assertThat(servicoRepository.findByUsuarioId(bia.getId())).hasSize(1);
	}

	@Test
	void naoEncontraServicoDeOutraUsuaria() {
		Servico daAna = criarServico(ana, "Serviço da Ana", true);

		assertThat(servicoRepository.findByIdAndUsuarioId(daAna.getId(), ana.getId())).isPresent();
		assertThat(servicoRepository.findByIdAndUsuarioId(daAna.getId(), bia.getId())).isEmpty();
	}

	@Test
	void filtraServicosAtivosEInativosSemVazarEntreUsuarias() {
		criarServico(ana, "Ativo da Ana", true);
		criarServico(ana, "Inativo da Ana", false);
		criarServico(bia, "Ativo da Bia", true);
		criarServico(bia, "Inativo da Bia", false);

		assertThat(servicoRepository.findByUsuarioIdAndAtivo(ana.getId(), true))
				.extracting(Servico::getNome).containsExactly("Ativo da Ana");
		assertThat(servicoRepository.findByUsuarioIdAndAtivo(ana.getId(), false))
				.extracting(Servico::getNome).containsExactly("Inativo da Ana");
	}

	@Test
	void naoAlteraUsuarioNemDataCriacaoEAtualizaDataAtualizacao() {
		Servico salvo = criarServico(ana, "Antes", true);
		Servico inicial = servicoRepository.findById(salvo.getId()).orElseThrow();

		inicial.setNome("Depois");
		inicial.setUsuario(bia);
		inicial.setDataCriacao(inicial.getDataCriacao().minusYears(1));
		servicoRepository.saveAndFlush(inicial);

		assertThat(jdbc.queryForObject("SELECT usuario_id FROM servico WHERE id = ?", Long.class, salvo.getId()))
				.isEqualTo(ana.getId());
		Servico atualizado = servicoRepository.findById(salvo.getId()).orElseThrow();
		assertThat(atualizado.getNome()).isEqualTo("Depois");
		assertThat(atualizado.getDataAtualizacao()).isAfter(salvo.getDataAtualizacao());
		assertThat(jdbc.queryForObject("SELECT data_criacao FROM servico WHERE id = ?",
				java.sql.Timestamp.class, salvo.getId()).toLocalDateTime())
				.isCloseTo(salvo.getDataCriacao(), org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
	}

	@Test
	void bancoRejeitaPrecoInvalido() {
		for (String preco : new String[] { "0", "-1.00" }) {
			assertThatThrownBy(() -> inserir(ana.getId(), preco, 30))
					.isInstanceOf(DataIntegrityViolationException.class);
		}
	}

	@Test
	void bancoRejeitaDuracaoInvalida() {
		for (int duracao : new int[] { 0, -15 }) {
			assertThatThrownBy(() -> inserir(ana.getId(), "50.00", duracao))
					.isInstanceOf(DataIntegrityViolationException.class);
		}
	}

	@Test
	void bancoRejeitaServicoSemUsuarioOuComUsuarioInexistente() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO servico (usuario_id, nome, preco, duracao_minutos) VALUES (NULL, 'X', 10, 30)"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> inserir(-1L, "10.00", 30))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	private void inserir(Long usuarioId, String preco, int duracao) {
		jdbc.update("INSERT INTO servico (usuario_id, nome, preco, duracao_minutos) VALUES (?, 'X', ?::numeric, ?)",
				usuarioId, preco, duracao);
	}

}
