package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.belagest.BelaGest.support.PostgresTestConfig;

/**
 * Atualização V6 -> V7 sobre dados existentes, em um banco descartável no mesmo container,
 * e verificação de que os checksums das migrations V1 a V6 não mudaram.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class FinanceiroUpgradeMigrationIT {

	// Checksums do Flyway das migrations V1 a V6, registrados antes da criação da V7
	private static final Map<String, Integer> CHECKSUMS_V1_A_V6 = Map.of(
			"1", -1858185131,
			"2", -938612844,
			"3", -491038245,
			"4", -1955722389,
			"5", -1040645721,
			"6", -57069085);

	@Autowired
	private PostgreSQLContainer postgres;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void checksumsDasMigrationsV1AV6PermanecemIguais() {
		assertThat(checksums(jdbc)).containsExactlyInAnyOrderEntriesOf(CHECKSUMS_V1_A_V6);
	}

	@Test
	void v7SeAplicaSobreDadosExistentesSemPerdaEHabilitaOModuloFinanceiro() throws SQLException {
		String banco = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
		jdbc.execute("CREATE DATABASE " + banco);
		try {
			String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + banco + "$1");

			// Estado do produto antes do módulo financeiro
			flyway(url, "6").migrate();
			Long usuarioId;
			Long clienteId;
			Long agendamentoId;
			try (Connection conexao = conectar(url)) {
				usuarioId = inserir(conexao, "INSERT INTO usuario (nome, email, senha_hash) VALUES ('Ana', 'ana@exemplo.com', 'h') RETURNING id");
				clienteId = inserir(conexao, "INSERT INTO cliente (usuario_id, nome, telefone) VALUES (" + usuarioId + ", 'Carla', '11999990000') RETURNING id");
				Long servicoId = inserir(conexao, "INSERT INTO servico (usuario_id, nome, preco, duracao_minutos) VALUES (" + usuarioId + ", 'Limpeza', 80.50, 60) RETURNING id");
				agendamentoId = inserir(conexao, "INSERT INTO agendamento (usuario_id, cliente_id, data_hora_inicio, status) VALUES (" + usuarioId + ", " + clienteId + ", '2026-12-21 10:00:00-03', 'CONFIRMADO') RETURNING id");
				inserir(conexao, "INSERT INTO agendamento_servico (agendamento_id, servico_id, preco_aplicado, duracao_aplicada) VALUES (" + agendamentoId + ", " + servicoId + ", 80.50, 60) RETURNING id");
			}
			Map<String, Integer> antes = checksums(url);
			assertThat(antes).containsExactlyInAnyOrderEntriesOf(CHECKSUMS_V1_A_V6);

			// Aplica a V7 sobre os dados existentes
			flyway(url, "7").migrate();

			try (Connection conexao = conectar(url)) {
				assertThat(contar(conexao, "SELECT count(*) FROM usuario")).isEqualTo(1);
				assertThat(contar(conexao, "SELECT count(*) FROM cliente WHERE id = " + clienteId + " AND nome = 'Carla'")).isEqualTo(1);
				assertThat(contar(conexao, "SELECT count(*) FROM agendamento WHERE id = " + agendamentoId + " AND status = 'CONFIRMADO'")).isEqualTo(1);
				assertThat(contar(conexao, "SELECT count(*) FROM agendamento_servico WHERE preco_aplicado = 80.50")).isEqualTo(1);
				assertThat(contar(conexao, """
						SELECT count(*) FROM pg_constraint WHERE conname IN
						('uk_cliente_id_usuario', 'uk_agendamento_id_usuario')""")).isEqualTo(2);
				assertThat(contar(conexao, "SELECT count(*) FROM lancamento_financeiro")).isZero();

				// Os dados antigos já podem ser referenciados pelo módulo financeiro
				Long categoriaId = inserir(conexao, "INSERT INTO categoria_financeira (usuario_id, nome, tipo) VALUES (" + usuarioId + ", 'Serviços', 'RECEITA') RETURNING id");
				inserir(conexao, """
						INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, agendamento_id,
						    descricao, valor, data_pagamento, forma_pagamento)
						VALUES (%d, 'RECEITA', 'PAGO', %d, %d, 'Sinal', 40.25, '2026-12-14', 'PIX') RETURNING id
						""".formatted(usuarioId, categoriaId, agendamentoId));
				assertThat(contar(conexao, "SELECT count(*) FROM lancamento_financeiro WHERE agendamento_id = " + agendamentoId)).isEqualTo(1);
			}

			Map<String, Integer> depois = checksums(url);
			assertThat(depois.keySet()).containsExactlyInAnyOrder("1", "2", "3", "4", "5", "6", "7");
			for (String versao : List.of("1", "2", "3", "4", "5", "6")) {
				assertThat(depois.get(versao)).as("V" + versao).isEqualTo(antes.get(versao));
			}
			try (Connection conexao = conectar(url)) {
				assertThat(contar(conexao, "SELECT count(*) FROM flyway_schema_history WHERE version = '7' AND success")).isEqualTo(1);
			}
		}
		finally {
			jdbc.execute("DROP DATABASE IF EXISTS " + banco + " WITH (FORCE)");
		}
	}

	private Flyway flyway(String url, String destino) {
		return Flyway.configure()
				.dataSource(url, postgres.getUsername(), postgres.getPassword())
				.locations("classpath:db/migration")
				.target(destino)
				.load();
	}

	private Connection conectar(String url) throws SQLException {
		return DriverManager.getConnection(url, postgres.getUsername(), postgres.getPassword());
	}

	private static Map<String, Integer> checksums(JdbcTemplate jdbc) {
		Map<String, Integer> resultado = new LinkedHashMap<>();
		jdbc.query("""
				SELECT version, checksum FROM flyway_schema_history
				WHERE version IS NOT NULL AND version::int <= 6 ORDER BY installed_rank""", rs -> {
			resultado.put(rs.getString("version"), rs.getInt("checksum"));
		});
		return resultado;
	}

	private Map<String, Integer> checksums(String url) throws SQLException {
		Map<String, Integer> resultado = new LinkedHashMap<>();
		try (Connection conexao = conectar(url); Statement st = conexao.createStatement();
				ResultSet rs = st.executeQuery("""
						SELECT version, checksum FROM flyway_schema_history
						WHERE version IS NOT NULL ORDER BY installed_rank""")) {
			while (rs.next()) {
				resultado.put(rs.getString("version"), rs.getInt("checksum"));
			}
		}
		return resultado;
	}

	private static Long inserir(Connection conexao, String sql) throws SQLException {
		try (PreparedStatement ps = conexao.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static int contar(Connection conexao, String sql) throws SQLException {
		try (Statement st = conexao.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			rs.next();
			return rs.getInt(1);
		}
	}

}
