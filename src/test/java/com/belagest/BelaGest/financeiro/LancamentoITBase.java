package com.belagest.BelaGest.financeiro;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

import com.belagest.BelaGest.agendamento.AgendamentoComando;
import com.belagest.BelaGest.agendamento.AgendamentoService;
import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.financeiro.dto.LancamentoRequest;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoRepository;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

/**
 * Base dos ITs de lançamentos: PostgreSQL real, sem @Transactional (os services abrem e
 * confirmam as próprias transações), com a usuária vinda do JWT no SecurityContext.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
abstract class LancamentoITBase {

	protected static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

	@Autowired
	protected LancamentoFinanceiroService service;

	@Autowired
	protected AgendamentoService agendamentoService;

	@Autowired
	protected UsuarioRepository usuarios;

	@Autowired
	protected ClienteRepository clientes;

	@Autowired
	protected ServicoRepository servicos;

	@Autowired
	protected JdbcTemplate jdbc;

	protected ExecutorService executor;
	protected Usuario ana;
	protected Usuario bia;
	protected Cliente clienteAna;
	protected Cliente clienteBia;
	protected Servico servico; // 100.00
	protected Long agendamento; // da Ana, total 100.00
	protected Long receitaAna;
	protected Long despesaAna;
	protected Long receitaInativaAna;
	protected Long receitaBia;

	@BeforeEach
	void prepararBase() {
		limpar();
		executor = Executors.newFixedThreadPool(8);
		ana = criarUsuario("ana@exemplo.com");
		bia = criarUsuario("bia@exemplo.com");
		clienteAna = criarCliente(ana, "Carla");
		clienteBia = criarCliente(bia, "Elisa");
		receitaAna = categoria(ana, "Serviços", "RECEITA", true);
		despesaAna = categoria(ana, "Aluguel", "DESPESA", true);
		receitaInativaAna = categoria(ana, "Antiga", "RECEITA", false);
		receitaBia = categoria(bia, "Serviços", "RECEITA", true);
		autenticarComo(ana);
		servico = criarServico(ana, "Limpeza", "100.00");
		agendamento = novoAgendamento(30);
	}

	@AfterEach
	void limpar() {
		SecurityContextHolder.clearContext();
		if (executor != null) {
			executor.shutdownNow();
		}
		jdbc.update("DELETE FROM operacao_idempotente");
		jdbc.update("DELETE FROM lancamento_status_historico");
		jdbc.update("DELETE FROM lancamento_financeiro");
		jdbc.update("DELETE FROM despesa_recorrente");
		jdbc.update("DELETE FROM categoria_financeira");
		jdbc.update("DELETE FROM agendamento_status_historico");
		jdbc.update("DELETE FROM agendamento_servico");
		jdbc.update("DELETE FROM agendamento");
		jdbc.update("DELETE FROM servico");
		jdbc.update("DELETE FROM cliente");
		jdbc.update("DELETE FROM usuario");
	}

	// ------------------------------------------------------------------ fixtures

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

	protected Servico criarServico(Usuario dona, String nome, String preco) {
		Servico servico = new Servico();
		servico.setUsuario(dona);
		servico.setNome(nome);
		servico.setPreco(new BigDecimal(preco));
		servico.setDuracaoMinutos(60);
		servico.setAtivo(true);
		return servicos.save(servico);
	}

	protected Long categoria(Usuario dona, String nome, String tipo, boolean ativa) {
		return jdbc.queryForObject("""
				INSERT INTO categoria_financeira (usuario_id, nome, tipo, ativa) VALUES (?, ?, ?, ?) RETURNING id""",
				Long.class, dona.getId(), nome, tipo, ativa);
	}

	/** Agendamento da Ana com o serviço de 100.00, {@code dias} à frente, às 10h (horários distintos por dia). */
	protected Long novoAgendamento(int dias) {
		Instant inicio = LocalDate.now(FUSO).plusDays(dias).atTime(10, 0).atZone(FUSO).toInstant();
		return agendamentoService.criar(
				new AgendamentoComando(clienteAna.getId(), inicio, List.of(servico.getId()), null)).id();
	}

	protected static void autenticarComo(Usuario usuario) {
		Jwt jwt = Jwt.withTokenValue("token-de-teste")
				.header("alg", "HS256")
				.subject(String.valueOf(usuario.getId()))
				.issuedAt(Instant.now())
				.expiresAt(Instant.now().plusSeconds(600))
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
	}

	protected <T> Future<T> como(Usuario usuario, Callable<T> tarefa) {
		return executor.submit(() -> {
			autenticarComo(usuario);
			try {
				return tarefa.call();
			}
			finally {
				SecurityContextHolder.clearContext();
			}
		});
	}

	protected static <T> T aguardar(Future<T> futuro) throws Exception {
		return futuro.get(30, TimeUnit.SECONDS);
	}

	// ------------------------------------------------------------------ requisições

	protected static LocalDate hoje() {
		return LocalDate.now(FUSO);
	}

	protected static BigDecimal bd(String valor) {
		return new BigDecimal(valor);
	}

	protected LancamentoRequest receitaPendente(String valor) {
		return new LancamentoRequest(TipoLancamento.RECEITA, null, receitaAna, "Atendimento", bd(valor),
				hoje().plusDays(5), null, null, null, null, null);
	}

	protected LancamentoRequest despesaPendente(String valor) {
		return new LancamentoRequest(TipoLancamento.DESPESA, null, despesaAna, "Aluguel do salão", bd(valor),
				hoje().plusDays(5), null, null, null, null, null);
	}

	protected LancamentoRequest receitaPaga(String valor) {
		return new LancamentoRequest(TipoLancamento.RECEITA, StatusLancamento.PAGO, receitaAna, "Atendimento",
				bd(valor), null, hoje(), FormaPagamento.PIX, null, null, null);
	}

	protected LancamentoRequest despesaPaga(String valor) {
		return new LancamentoRequest(TipoLancamento.DESPESA, StatusLancamento.PAGO, despesaAna, "Aluguel do salão",
				bd(valor), null, hoje(), FormaPagamento.DINHEIRO, null, null, null);
	}

	protected static LancamentoRequest comAgendamento(LancamentoRequest r, Long agendamentoId) {
		return new LancamentoRequest(r.tipo(), r.status(), r.categoriaId(), r.descricao(), r.valor(),
				r.dataVencimento(), r.dataPagamento(), r.formaPagamento(), r.observacoes(), agendamentoId,
				r.clienteId());
	}

	protected static LancamentoRequest comCliente(LancamentoRequest r, Long clienteId) {
		return new LancamentoRequest(r.tipo(), r.status(), r.categoriaId(), r.descricao(), r.valor(),
				r.dataVencimento(), r.dataPagamento(), r.formaPagamento(), r.observacoes(), r.agendamentoId(),
				clienteId);
	}

	protected static LancamentoRequest comCategoria(LancamentoRequest r, Long categoriaId) {
		return new LancamentoRequest(r.tipo(), r.status(), categoriaId, r.descricao(), r.valor(),
				r.dataVencimento(), r.dataPagamento(), r.formaPagamento(), r.observacoes(), r.agendamentoId(),
				r.clienteId());
	}

	protected static LancamentoRequest comData(LancamentoRequest r, LocalDate vencimento, LocalDate pagamento) {
		return new LancamentoRequest(r.tipo(), r.status(), r.categoriaId(), r.descricao(), r.valor(),
				vencimento, pagamento, r.formaPagamento(), r.observacoes(), r.agendamentoId(), r.clienteId());
	}

	protected static LancamentoRequest comForma(LancamentoRequest r, FormaPagamento forma) {
		return new LancamentoRequest(r.tipo(), r.status(), r.categoriaId(), r.descricao(), r.valor(),
				r.dataVencimento(), r.dataPagamento(), forma, r.observacoes(), r.agendamentoId(), r.clienteId());
	}

	// ------------------------------------------------------------------ consultas ao banco

	protected long contarLancamentos() {
		return jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro", Long.class);
	}

	protected long contarHistorico() {
		return jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico", Long.class);
	}

	protected String statusNoBanco(Long id) {
		return jdbc.queryForObject("SELECT status FROM lancamento_financeiro WHERE id = ?", String.class, id);
	}

	protected BigDecimal totalPago(Long agendamentoId) {
		return jdbc.queryForObject("""
				SELECT coalesce(sum(valor), 0) FROM lancamento_financeiro
				WHERE agendamento_id = ? AND status = 'PAGO'""", BigDecimal.class, agendamentoId);
	}

	/** Estorno pago (ainda sem API): insere diretamente para testar o cálculo de saldo. */
	protected Long estorno(Long origemId, String valor) {
		return jdbc.queryForObject("""
				INSERT INTO lancamento_financeiro (usuario_id, tipo, status, origem_id, tipo_origem, descricao,
				    valor, data_pagamento, forma_pagamento)
				VALUES (?, 'ESTORNO', 'PAGO', ?, 'RECEITA', 'Estorno', ?, CURRENT_DATE, 'DINHEIRO') RETURNING id""",
				Long.class, ana.getId(), origemId, bd(valor));
	}
}
