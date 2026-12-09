package com.belagest.BelaGest.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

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
class ClienteRepositoryIT {

	@Autowired
	private ClienteRepository clienteRepository;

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

	// Outros ITs executam "DELETE FROM usuario"; os clientes precisam sair antes (FK)
	@AfterEach
	void limpar() {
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

	@Test
	void persisteTodosOsCamposEPreencheDatas() {
		Cliente cliente = new Cliente();
		cliente.setUsuario(ana);
		cliente.setNome("Carla");
		cliente.setTelefone("11988887777");
		cliente.setEmail("carla@exemplo.com");
		cliente.setDataNascimento(LocalDate.of(1990, 5, 20));
		cliente.setObservacoes("Alergia a amônia");

		Cliente salvo = clienteRepository.save(cliente);

		Cliente lido = clienteRepository.findByIdAndUsuarioId(salvo.getId(), ana.getId()).orElseThrow();
		assertThat(lido.getNome()).isEqualTo("Carla");
		assertThat(lido.getTelefone()).isEqualTo("11988887777");
		assertThat(lido.getEmail()).isEqualTo("carla@exemplo.com");
		assertThat(lido.getDataNascimento()).isEqualTo(LocalDate.of(1990, 5, 20));
		assertThat(lido.getObservacoes()).isEqualTo("Alergia a amônia");
		assertThat(lido.getDataCriacao()).isNotNull();
		assertThat(lido.getDataAtualizacao()).isNotNull();
	}

	@Test
	void listaApenasClientesDaUsuariaProprietaria() {
		criarCliente(ana, "Cliente 1 da Ana");
		criarCliente(ana, "Cliente 2 da Ana");
		criarCliente(bia, "Cliente da Bia");

		assertThat(clienteRepository.findByUsuarioId(ana.getId()))
				.extracting(Cliente::getNome)
				.containsExactlyInAnyOrder("Cliente 1 da Ana", "Cliente 2 da Ana");
		assertThat(clienteRepository.findByUsuarioId(bia.getId())).hasSize(1);
	}

	@Test
	void naoEncontraClienteDeOutraUsuaria() {
		Cliente daAna = criarCliente(ana, "Cliente da Ana");

		assertThat(clienteRepository.findByIdAndUsuarioId(daAna.getId(), ana.getId())).isPresent();
		assertThat(clienteRepository.findByIdAndUsuarioId(daAna.getId(), bia.getId())).isEmpty();
	}

	@Test
	void permiteTelefoneEEmailRepetidosEntreClientes() {
		for (Usuario dona : new Usuario[] { ana, ana, bia }) {
			Cliente cliente = new Cliente();
			cliente.setUsuario(dona);
			cliente.setNome("Repetida");
			cliente.setTelefone("11999990000");
			cliente.setEmail("repetido@exemplo.com");
			clienteRepository.save(cliente);
		}

		assertThat(clienteRepository.count()).isEqualTo(3);
	}

	@Test
	void atualizaDataAtualizacaoAoModificarSemAlterarDataCriacao() {
		Cliente salvo = criarCliente(ana, "Antes");
		Cliente inicial = clienteRepository.findById(salvo.getId()).orElseThrow();

		inicial.setNome("Depois");
		clienteRepository.saveAndFlush(inicial);

		Cliente atualizado = clienteRepository.findById(salvo.getId()).orElseThrow();
		assertThat(atualizado.getNome()).isEqualTo("Depois");
		assertThat(atualizado.getDataCriacao()).isEqualTo(inicial.getDataCriacao());
		assertThat(atualizado.getDataAtualizacao()).isAfter(inicial.getDataAtualizacao());
	}

	@Test
	void bancoRejeitaClienteSemUsuarioOuComUsuarioInexistente() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO cliente (usuario_id, nome, telefone) VALUES (NULL, 'X', '1')"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO cliente (usuario_id, nome, telefone) VALUES (-1, 'X', '1')"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

}
