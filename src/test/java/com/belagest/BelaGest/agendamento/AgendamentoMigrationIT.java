package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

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

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class AgendamentoMigrationIT {

	@Autowired
	private JdbcTemplate jdbc;

	private Long usuarioId;
	private Long clienteId;
	private Long servicoId;
	private Long agendamentoId;

	@BeforeEach
	void prepararDados() {
		usuarioId = jdbc.queryForObject("""
				INSERT INTO usuario (nome, email, senha_hash) VALUES ('Teste', ?, 'hash') RETURNING id
				""", Long.class, UUID.randomUUID() + "@exemplo.com");
		clienteId = jdbc.queryForObject("""
				INSERT INTO cliente (usuario_id, nome, telefone) VALUES (?, 'Cliente', '123') RETURNING id
				""", Long.class, usuarioId);
		servicoId = jdbc.queryForObject("""
				INSERT INTO servico (usuario_id, nome, preco, duracao_minutos)
				VALUES (?, 'Serviço', 10, 30) RETURNING id
				""", Long.class, usuarioId);
		agendamentoId = jdbc.queryForObject("""
				INSERT INTO agendamento (usuario_id, cliente_id, data_hora_inicio)
				VALUES (?, ?, '2026-12-01 10:00:00-03') RETURNING id
				""", Long.class, usuarioId, clienteId);
	}

	@AfterEach
	void limparDados() {
		if (agendamentoId != null) {
			jdbc.update("DELETE FROM agendamento_status_historico WHERE agendamento_id = ?", agendamentoId);
			jdbc.update("DELETE FROM agendamento_servico WHERE agendamento_id = ?", agendamentoId);
			jdbc.update("DELETE FROM agendamento WHERE id = ?", agendamentoId);
		}
		if (servicoId != null) jdbc.update("DELETE FROM servico WHERE id = ?", servicoId);
		if (clienteId != null) jdbc.update("DELETE FROM cliente WHERE id = ?", clienteId);
		if (usuarioId != null) jdbc.update("DELETE FROM usuario WHERE id = ?", usuarioId);
	}

	@Test
	void flywayAplicouV6ETabelasRestricoesEIndicesExistem() {
		assertThat(jdbc.queryForObject("""
				SELECT success FROM flyway_schema_history WHERE version = '6'
				""", Boolean.class)).isTrue();
		assertThat(jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = current_schema()
				AND table_name IN ('agendamento', 'agendamento_servico', 'agendamento_status_historico')
				""", String.class)).containsExactlyInAnyOrder(
						"agendamento", "agendamento_servico", "agendamento_status_historico");
		assertThat(jdbc.queryForList("""
				SELECT conname FROM pg_constraint
				WHERE connamespace = current_schema()::regnamespace
				AND conname IN ('fk_agendamento_usuario', 'fk_agendamento_cliente',
				    'fk_agendamento_servico_agendamento', 'fk_agendamento_servico_servico',
				    'fk_agendamento_status_historico_agendamento', 'fk_agendamento_status_historico_usuario',
				    'ck_agendamento_status', 'ck_agendamento_servico_preco_positivo',
				    'ck_agendamento_servico_duracao_positiva', 'uk_agendamento_servico',
				    'ck_agendamento_status_historico_anterior', 'ck_agendamento_status_historico_novo')
				""", String.class)).hasSize(12);
		assertThat(jdbc.queryForList("""
				SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()
				AND indexname IN ('idx_agendamento_usuario_inicio', 'idx_agendamento_cliente_id',
				    'idx_agendamento_servico_servico_id', 'idx_agendamento_status_historico_agendamento_data',
				    'uk_agendamento_servico')
				""", String.class)).hasSize(5);
	}

	@Test
	void defaultsCamposOpcionaisETiposDeDataSeguemContrato() {
		var agendamento = jdbc.queryForMap("SELECT * FROM agendamento WHERE id = ?", agendamentoId);
		assertThat(agendamento.get("status")).isEqualTo("AGENDADO");
		assertThat(agendamento.get("observacoes")).isNull();
		assertThat(agendamento.get("data_cancelamento")).isNull();
		assertThat(agendamento.get("data_criacao")).isNotNull();
		assertThat(agendamento.get("data_atualizacao")).isNotNull();
		assertThat(jdbc.queryForObject("""
				SELECT data_hora_inicio = '2026-12-01 13:00:00+00'::timestamptz
				FROM agendamento WHERE id = ?
				""", Boolean.class, agendamentoId)).isTrue();

		jdbc.update("""
				INSERT INTO agendamento_status_historico (agendamento_id, status_novo, alterado_por_usuario_id)
				VALUES (?, 'AGENDADO', ?)
				""", agendamentoId, usuarioId);
		var historico = jdbc.queryForMap("""
				SELECT * FROM agendamento_status_historico WHERE agendamento_id = ?
				""", agendamentoId);
		assertThat(historico.get("status_anterior")).isNull();
		assertThat(historico.get("motivo")).isNull();
		assertThat(historico.get("data_alteracao")).isNotNull();

		assertThat(jdbc.queryForList("""
				SELECT column_name FROM information_schema.columns
				WHERE table_schema = current_schema()
				AND ((table_name = 'agendamento' AND column_name IN ('data_hora_inicio', 'data_cancelamento'))
				  OR (table_name = 'agendamento_status_historico' AND column_name = 'data_alteracao'))
				AND data_type = 'timestamp with time zone'
				""", String.class)).containsExactlyInAnyOrder("data_hora_inicio", "data_cancelamento", "data_alteracao");
		assertThat(jdbc.queryForList("""
				SELECT column_name FROM information_schema.columns
				WHERE table_schema = current_schema() AND table_name = 'agendamento'
				AND column_name IN ('data_criacao', 'data_atualizacao')
				AND data_type = 'timestamp without time zone'
				""", String.class)).containsExactlyInAnyOrder("data_criacao", "data_atualizacao");
	}

	@Test
	void statusValidosSaoAceitosEStatusInvalidosOuNulosSaoRejeitados() {
		for (String status : List.of("AGENDADO", "CONFIRMADO", "CONCLUIDO", "CANCELADO")) {
			jdbc.update("UPDATE agendamento SET status = ? WHERE id = ?", status, agendamentoId);
			jdbc.update("""
					INSERT INTO agendamento_status_historico
					    (agendamento_id, status_anterior, status_novo, alterado_por_usuario_id)
					VALUES (?, ?, ?, ?)
					""", agendamentoId, status, status, usuarioId);
		}
		rejeita("23514", () -> jdbc.update("UPDATE agendamento SET status = 'INVALIDO' WHERE id = ?", agendamentoId));
		rejeita("23502", () -> jdbc.update("UPDATE agendamento SET status = NULL WHERE id = ?", agendamentoId));
		rejeita("23514", () -> inserirHistorico("INVALIDO", "AGENDADO", agendamentoId, usuarioId));
		rejeita("23514", () -> inserirHistorico("AGENDADO", "INVALIDO", agendamentoId, usuarioId));
		rejeita("23502", () -> inserirHistorico(null, null, agendamentoId, usuarioId));
	}

	@Test
	void servicosDevemTerValoresPositivosESerUnicosPorAgendamento() {
		inserirServico(agendamentoId, servicoId, "10.00", 30);
		rejeita("23505", () -> inserirServico(agendamentoId, servicoId, "20.00", 60));
		for (String preco : List.of("0", "-1")) {
			rejeita("23514", () -> inserirServico(agendamentoId, servicoId, preco, 30));
		}
		for (int duracao : List.of(0, -1)) {
			rejeita("23514", () -> inserirServico(agendamentoId, servicoId, "10", duracao));
		}
	}

	@Test
	void rejeitaChavesEstrangeirasInexistentesOuNulas() {
		rejeita("23503", () -> inserirAgendamento(-1L, clienteId));
		rejeita("23503", () -> inserirAgendamento(usuarioId, -1L));
		rejeita("23502", () -> inserirAgendamento(null, clienteId));
		rejeita("23502", () -> inserirAgendamento(usuarioId, null));
		rejeita("23503", () -> inserirServico(-1L, servicoId, "10", 30));
		rejeita("23503", () -> inserirServico(agendamentoId, -1L, "10", 30));
		rejeita("23502", () -> inserirServico(null, servicoId, "10", 30));
		rejeita("23502", () -> inserirServico(agendamentoId, null, "10", 30));
		rejeita("23503", () -> inserirHistorico(null, "AGENDADO", -1L, usuarioId));
		rejeita("23503", () -> inserirHistorico(null, "AGENDADO", agendamentoId, -1L));
		rejeita("23502", () -> inserirHistorico(null, "AGENDADO", null, usuarioId));
		rejeita("23502", () -> inserirHistorico(null, "AGENDADO", agendamentoId, null));
	}

	@Test
	void referenciasImpedemExclusaoEmCascata() {
		inserirServico(agendamentoId, servicoId, "10", 30);
		inserirHistorico(null, "AGENDADO", agendamentoId, usuarioId);
		rejeita("23503", () -> jdbc.update("DELETE FROM usuario WHERE id = ?", usuarioId));
		rejeita("23503", () -> jdbc.update("DELETE FROM cliente WHERE id = ?", clienteId));
		rejeita("23503", () -> jdbc.update("DELETE FROM servico WHERE id = ?", servicoId));
		rejeita("23503", () -> jdbc.update("DELETE FROM agendamento WHERE id = ?", agendamentoId));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento_status_historico WHERE agendamento_id = ?",
				Integer.class, agendamentoId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento_servico WHERE agendamento_id = ?",
				Integer.class, agendamentoId)).isEqualTo(1);
	}

	private void inserirAgendamento(Long usuario, Long cliente) {
		jdbc.update("""
				INSERT INTO agendamento (usuario_id, cliente_id, data_hora_inicio) VALUES (?, ?, now())
				""", usuario, cliente);
	}

	private void inserirServico(Long agendamento, Long servico, String preco, int duracao) {
		jdbc.update("""
				INSERT INTO agendamento_servico (agendamento_id, servico_id, preco_aplicado, duracao_aplicada)
				VALUES (?, ?, ?::numeric, ?)
				""", agendamento, servico, preco, duracao);
	}

	private void inserirHistorico(String anterior, String novo, Long agendamento, Long usuario) {
		jdbc.update("""
				INSERT INTO agendamento_status_historico
				    (agendamento_id, status_anterior, status_novo, alterado_por_usuario_id)
				VALUES (?, ?, ?, ?)
				""", agendamento, anterior, novo, usuario);
	}

	private void rejeita(String sqlState, Runnable operacao) {
		assertThatThrownBy(operacao::run)
				.isInstanceOfSatisfying(DataIntegrityViolationException.class, erro -> {
					assertThat(erro.getMostSpecificCause()).isInstanceOf(SQLException.class);
					assertThat(((SQLException) erro.getMostSpecificCause()).getSQLState()).isEqualTo(sqlState);
				});
	}
}
