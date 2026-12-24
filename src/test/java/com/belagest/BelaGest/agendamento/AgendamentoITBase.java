package com.belagest.BelaGest.agendamento;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;

import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoRepository;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

/**
 * Base dos ITs de agenda. Sem @Transactional: os services abrem e confirmam as próprias
 * transações em PostgreSQL real, então os dados precisam ser removidos explicitamente.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
abstract class AgendamentoITBase {

	@Autowired
	protected AgendamentoService service;

	@Autowired
	protected UsuarioRepository usuarios;

	@Autowired
	protected ClienteRepository clientes;

	@Autowired
	protected ServicoRepository servicos;

	@Autowired
	protected JdbcTemplate jdbc;

	protected Usuario ana;
	protected Usuario bia;
	protected Cliente clienteAna;
	protected Cliente clienteBia;

	@BeforeEach
	void prepararBase() {
		limpar();
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
		clienteAna = criarCliente(ana, "Carla");
		clienteBia = criarCliente(bia, "Elisa");
		autenticarComo(ana);
	}

	@AfterEach
	void limpar() {
		SecurityContextHolder.clearContext();
		jdbc.update("DELETE FROM operacao_idempotente");
		jdbc.update("DELETE FROM agendamento_status_historico");
		jdbc.update("DELETE FROM agendamento_servico");
		jdbc.update("DELETE FROM agendamento");
		jdbc.update("DELETE FROM servico");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	protected Usuario criarUsuario(String email) {
		Usuario usuario = new Usuario();
		usuario.setNome("Usuária");
		usuario.setEmail(email);
		usuario.setSenhaHash("hash");
		return usuarios.save(usuario);
	}

	protected Cliente criarCliente(Usuario dona, String nome) {
		Cliente cliente = new Cliente();
		cliente.setUsuario(dona);
		cliente.setNome(nome);
		cliente.setTelefone("11999990000");
		return clientes.save(cliente);
	}

	protected Servico criarServico(Usuario dona, String nome, String preco, int minutos, boolean ativo) {
		Servico servico = new Servico();
		servico.setUsuario(dona);
		servico.setNome(nome);
		servico.setPreco(new BigDecimal(preco));
		servico.setDuracaoMinutos(minutos);
		servico.setAtivo(ativo);
		return servicos.save(servico);
	}

	protected Servico criarServico(Usuario dona, String nome, String preco, int minutos) {
		return criarServico(dona, nome, preco, minutos, true);
	}

	// UsuarioAtual lê o JWT do SecurityContext (por thread), como numa requisição real
	protected static void autenticarComo(Usuario usuario) {
		Jwt jwt = Jwt.withTokenValue("token-de-teste")
				.header("alg", "HS256")
				.subject(String.valueOf(usuario.getId()))
				.issuedAt(Instant.now())
				.expiresAt(Instant.now().plusSeconds(600))
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
	}

	/** Instante de um horário local de America/Sao_Paulo, {@code dias} à frente de hoje. */
	protected static Instant em(int dias, int hora, int minuto) {
		return LocalDate.now(HorarioComercial.FUSO).plusDays(dias).atTime(hora, minuto)
				.atZone(HorarioComercial.FUSO).toInstant();
	}

	protected static AgendamentoComando comando(Cliente cliente, Instant inicio, Servico... servicos) {
		return new AgendamentoComando(cliente.getId(), inicio,
				java.util.Arrays.stream(servicos).map(Servico::getId).toList(), null);
	}

	protected long contar(String tabela) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Long.class);
	}

	protected List<Map<String, Object>> historico(Long agendamentoId) {
		return jdbc.queryForList("""
				SELECT status_anterior, status_novo, motivo, alterado_por_usuario_id, data_alteracao
				FROM agendamento_status_historico WHERE agendamento_id = ? ORDER BY id
				""", agendamentoId);
	}

	protected Map<String, Object> item(Long agendamentoId, Long servicoId) {
		return jdbc.queryForMap("""
				SELECT preco_aplicado, duracao_aplicada FROM agendamento_servico
				WHERE agendamento_id = ? AND servico_id = ?
				""", agendamentoId, servicoId);
	}

	protected String statusNoBanco(Long agendamentoId) {
		return jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, agendamentoId);
	}
}
