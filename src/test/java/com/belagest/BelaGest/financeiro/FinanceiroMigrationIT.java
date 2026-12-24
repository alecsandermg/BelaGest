package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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

/**
 * Esquema da migration V7 (módulo financeiro) em PostgreSQL real: tipos, restrições CHECK,
 * UNIQUE, chaves estrangeiras compostas (isolamento entre usuárias) e índices.
 * Não há triggers: imutabilidade e exclusão são tratadas pela aplicação.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class FinanceiroMigrationIT {

	private static final LocalDate DATA = LocalDate.of(2026, 12, 20);

	@Autowired
	private JdbcTemplate jdbc;

	private final List<Long> usuarios = new ArrayList<>();

	private Long ana;
	private Long bia;
	private Long clienteAna;
	private Long clienteBia;
	private Long agendamentoAna;
	private Long agendamentoBia;
	private Long catReceitaAna;
	private Long catDespesaAna;
	private Long catReceitaBia;
	private Long catDespesaBia;

	@BeforeEach
	void prepararDados() {
		ana = usuario();
		bia = usuario();
		clienteAna = inserir("cliente", "usuario_id", ana, "nome", "Cliente Ana", "telefone", "11999990000");
		clienteBia = inserir("cliente", "usuario_id", bia, "nome", "Cliente Bia", "telefone", "11999990001");
		agendamentoAna = inserir("agendamento", "usuario_id", ana, "cliente_id", clienteAna,
				"data_hora_inicio", "2026-12-21 10:00:00-03");
		agendamentoBia = inserir("agendamento", "usuario_id", bia, "cliente_id", clienteBia,
				"data_hora_inicio", "2026-12-21 10:00:00-03");
		catReceitaAna = categoria(ana, "Serviços", "RECEITA");
		catDespesaAna = categoria(ana, "Aluguel", "DESPESA");
		catReceitaBia = categoria(bia, "Serviços", "RECEITA");
		catDespesaBia = categoria(bia, "Aluguel", "DESPESA");
	}

	@AfterEach
	void limparDados() {
		for (Long id : usuarios) {
			jdbc.update("DELETE FROM lancamento_status_historico WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM lancamento_financeiro WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM despesa_recorrente WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM categoria_financeira WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM agendamento WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM cliente WHERE usuario_id = ?", id);
			jdbc.update("DELETE FROM usuario WHERE id = ?", id);
		}
		usuarios.clear();
	}

	// ------------------------------------------------------------------ existência e tipos

	@Test
	void flywayAplicouV7ETabelasConstraintsEIndicesExistem() {
		assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '7'",
				Boolean.class)).isTrue();
		assertThat(nomes("""
				SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()
				AND table_name IN ('categoria_financeira', 'despesa_recorrente', 'lancamento_financeiro',
				    'lancamento_status_historico')"""))
				.containsExactlyInAnyOrder("categoria_financeira", "despesa_recorrente",
						"lancamento_financeiro", "lancamento_status_historico");

		Set<String> restricoes = Set.copyOf(nomes("""
				SELECT conname FROM pg_constraint WHERE connamespace = current_schema()::regnamespace"""));
		assertThat(restricoes).contains(
				"uk_cliente_id_usuario", "uk_agendamento_id_usuario",
				"fk_categoria_usuario", "ck_categoria_tipo", "ck_categoria_nome", "uk_categoria_id_usuario_tipo",
				"fk_recorrente_usuario", "fk_recorrente_categoria", "ck_recorrente_tipo",
				"ck_recorrente_descricao", "ck_recorrente_valor_positivo", "ck_recorrente_dia_vencimento",
				"ck_recorrente_antecedencia", "ck_recorrente_competencia_primeiro_dia",
				"ck_recorrente_desativacao", "uk_recorrente_id_usuario",
				"fk_lancamento_usuario", "fk_lancamento_categoria", "fk_lancamento_agendamento",
				"fk_lancamento_cliente", "fk_lancamento_recorrente", "fk_lancamento_origem",
				"fk_lancamento_corrige", "ck_lancamento_tipo", "ck_lancamento_status",
				"ck_lancamento_forma_pagamento", "ck_lancamento_valor_positivo", "ck_lancamento_descricao",
				"ck_lancamento_observacoes", "ck_lancamento_categoria_estorno",
				"ck_lancamento_agendamento_receita", "ck_lancamento_cliente_receita",
				"ck_lancamento_origem_estorno", "ck_lancamento_tipo_origem", "ck_lancamento_estorno",
				"ck_lancamento_corrige", "ck_lancamento_recorrencia", "ck_lancamento_competencia_primeiro_dia",
				"ck_lancamento_vencimento_pendente", "ck_lancamento_pagamento_data",
				"ck_lancamento_pagamento_forma", "ck_lancamento_cancelamento_data",
				"ck_lancamento_cancelamento_motivo", "uk_lancamento_id_usuario",
				"uk_lancamento_id_usuario_tipo", "uk_lancamento_idempotencia",
				"fk_historico_usuario", "fk_historico_lancamento", "ck_historico_tipo_evento",
				"ck_historico_status_anterior", "ck_historico_status_novo", "ck_historico_origem",
				"ck_historico_alteracoes", "ck_historico_criacao", "ck_historico_transicao",
				"ck_historico_edicao");

		Set<String> indices = Set.copyOf(nomes("""
				SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()"""));
		assertThat(indices).contains(
				"uk_categoria_nome_tipo", "idx_categoria_usuario_ativa",
				"idx_recorrente_ativa_usuario", "idx_recorrente_categoria",
				"uk_lancamento_recorrencia_competencia", "uk_lancamento_correcao_unica",
				"idx_lancamento_vencimento", "idx_lancamento_pendente", "idx_lancamento_pago_periodo",
				"idx_lancamento_categoria", "idx_lancamento_categoria_pago", "idx_lancamento_agendamento",
				"idx_lancamento_agendamento_pendente", "idx_lancamento_origem", "idx_lancamento_cliente",
				"idx_historico_lancamento");
	}

	@Test
	void indicesParciaisEDeExpressaoTemADefinicaoEsperada() {
		assertThat(definicaoIndice("uk_categoria_nome_tipo")).contains("UNIQUE", "usuario_id", "tipo", "lower(");
		assertThat(definicaoIndice("uk_lancamento_recorrencia_competencia"))
				.contains("UNIQUE", "despesa_recorrente_id, competencia", "WHERE");
		assertThat(definicaoIndice("uk_lancamento_correcao_unica")).contains("UNIQUE", "corrige_id", "WHERE");
		assertThat(definicaoIndice("idx_lancamento_pago_periodo"))
				.contains("usuario_id, tipo, data_pagamento", "INCLUDE", "valor", "PAGO");
		assertThat(definicaoIndice("idx_lancamento_pendente")).contains("PENDENTE");
		assertThat(definicaoIndice("idx_lancamento_agendamento_pendente")).contains("PENDENTE", "agendamento_id");
		assertThat(definicaoIndice("idx_lancamento_origem")).contains("origem_id", "INCLUDE", "valor");
		assertThat(definicaoIndice("idx_recorrente_ativa_usuario")).contains("WHERE");
	}

	@Test
	void dinheiroEhNumeric10x2DatasDeNegocioSaoDateEAuditoriaEhTimestamptz() {
		for (String[] coluna : new String[][] { { "lancamento_financeiro", "valor" },
				{ "despesa_recorrente", "valor" } }) {
			var info = jdbc.queryForMap("""
					SELECT data_type, numeric_precision, numeric_scale FROM information_schema.columns
					WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?""",
					coluna[0], coluna[1]);
			assertThat(info.get("data_type")).isEqualTo("numeric");
			assertThat(info.get("numeric_precision")).isEqualTo(10);
			assertThat(info.get("numeric_scale")).isEqualTo(2);
		}
		for (String[] coluna : new String[][] { { "lancamento_financeiro", "data_vencimento" },
				{ "lancamento_financeiro", "data_pagamento" }, { "lancamento_financeiro", "competencia" },
				{ "despesa_recorrente", "competencia_inicio" } }) {
			assertThat(tipoDaColuna(coluna[0], coluna[1])).as(coluna[1]).isEqualTo("date");
		}
		for (String[] coluna : new String[][] { { "categoria_financeira", "data_criacao" },
				{ "categoria_financeira", "data_atualizacao" }, { "despesa_recorrente", "data_criacao" },
				{ "despesa_recorrente", "data_atualizacao" }, { "despesa_recorrente", "data_desativacao" },
				{ "lancamento_financeiro", "data_criacao" }, { "lancamento_financeiro", "data_atualizacao" },
				{ "lancamento_financeiro", "data_cancelamento" },
				{ "lancamento_status_historico", "data_alteracao" } }) {
			assertThat(tipoDaColuna(coluna[0], coluna[1])).as(coluna[1]).isEqualTo("timestamp with time zone");
		}
		assertThat(tipoDaColuna("lancamento_financeiro", "chave_idempotencia")).isEqualTo("uuid");
		assertThat(nomes("""
				SELECT table_name || '.' || column_name FROM information_schema.columns
				WHERE table_schema = current_schema()
				AND table_name IN ('categoria_financeira', 'despesa_recorrente', 'lancamento_financeiro',
				    'lancamento_status_historico')
				AND data_type = 'timestamp without time zone'""")).isEmpty();
	}

	@Test
	void naoHaTriggersDeNegocioNasTabelasFinanceiras() {
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid
				WHERE NOT t.tgisinternal AND c.relname IN ('categoria_financeira', 'despesa_recorrente',
				    'lancamento_financeiro', 'lancamento_status_historico')""", Integer.class)).isZero();
	}

	@Test
	void defaultsEOpcionaisSeguemOContrato() {
		Long cat = categoria(ana, "Outra", "RECEITA");
		var categoria = jdbc.queryForMap("SELECT * FROM categoria_financeira WHERE id = ?", cat);
		assertThat(categoria.get("ativa")).isEqualTo(true);
		assertThat(categoria.get("data_criacao")).isNotNull();
		assertThat(categoria.get("data_atualizacao")).isNotNull();

		var recorrente = jdbc.queryForMap("SELECT * FROM despesa_recorrente WHERE id = ?",
				recorrente(ana, catDespesaAna));
		assertThat(recorrente.get("tipo")).isEqualTo("DESPESA");
		assertThat(((Number) recorrente.get("antecedencia_dias")).intValue()).isEqualTo(5);
		assertThat(recorrente.get("ativa")).isEqualTo(true);
		assertThat(recorrente.get("data_desativacao")).isNull();

		var lancamento = jdbc.queryForMap("SELECT * FROM lancamento_financeiro WHERE id = ?", lancamento());
		assertThat(lancamento.get("status")).isEqualTo("PENDENTE");
		for (String opcional : List.of("agendamento_id", "cliente_id", "origem_id", "tipo_origem", "corrige_id",
				"tipo_corrigido", "despesa_recorrente_id", "competencia", "data_pagamento", "forma_pagamento",
				"motivo_cancelamento", "data_cancelamento", "observacoes", "chave_idempotencia")) {
			assertThat(lancamento.get(opcional)).as(opcional).isNull();
		}
		assertThat(lancamento.get("data_criacao")).isNotNull();
		assertThat(lancamento.get("data_atualizacao")).isNotNull();
	}

	// ------------------------------------------------------------------ isolamento entre usuárias

	@Test
	void restricoesUnicasCompostasDeClienteEAgendamentoExistem() {
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM pg_constraint WHERE contype = 'u'
				AND conname IN ('uk_cliente_id_usuario', 'uk_agendamento_id_usuario')""", Integer.class))
				.isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'uk_cliente_id_usuario'",
				String.class)).isEqualTo("UNIQUE (id, usuario_id)");
		assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'uk_agendamento_id_usuario'",
				String.class)).isEqualTo("UNIQUE (id, usuario_id)");
	}

	@Test
	void cadaChaveEstrangeiraCompostaRejeitaReferenciaDeOutraUsuaria() {
		rejeitaPor("fk_lancamento_categoria", () -> lancamento("categoria_id", catReceitaBia));
		rejeitaPor("fk_lancamento_cliente", () -> lancamento("cliente_id", clienteBia));
		rejeitaPor("fk_lancamento_agendamento", () -> lancamento("agendamento_id", agendamentoBia));
		rejeitaPor("fk_lancamento_recorrente", () -> lancamento("tipo", "DESPESA", "categoria_id", catDespesaAna,
				"despesa_recorrente_id", recorrente(bia, catDespesaBia), "competencia", DATA.withDayOfMonth(1)));
		rejeitaPor("fk_recorrente_categoria", () -> recorrente(ana, catDespesaBia));
		Long receitaBia = lancamento("usuario_id", bia, "categoria_id", catReceitaBia);
		rejeitaPor("fk_lancamento_origem", () -> estorno(ana, receitaBia));
		Long estornoBia = estorno(bia, lancamento("usuario_id", bia, "categoria_id", catReceitaBia));
		rejeitaPor("fk_lancamento_corrige", () -> lancamento("status", "PAGO", "data_pagamento", DATA,
				"forma_pagamento", "PIX", "corrige_id", estornoBia, "tipo_corrigido", "ESTORNO"));
		rejeitaPor("fk_historico_lancamento", () -> historico(ana, receitaBia, "CRIACAO", null, "PENDENTE", null));
	}

	@Test
	void referenciasDaMesmaUsuariaSaoAceitas() {
		lancamento("agendamento_id", agendamentoAna);
		lancamento("cliente_id", clienteAna);
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX");
		Long estorno = estorno(ana, receita);
		historico(ana, receita, "CRIACAO", null, "PENDENTE", null);
		assertThat(estorno).isNotNull();
	}

	@Test
	void usuariaInexistenteEhRejeitadaNasQuatroTabelas() {
		long inexistente = Long.MAX_VALUE;
		rejeitaPor("fk_categoria_usuario", () -> inserir("categoria_financeira", "usuario_id", inexistente,
				"nome", "X", "tipo", "RECEITA"));
		rejeita(() -> lancamento("usuario_id", inexistente));
		rejeita(() -> recorrente(inexistente, catDespesaAna));
		Long lanc = lancamento();
		rejeita(() -> historico(inexistente, lanc, "CRIACAO", null, "PENDENTE", null));
	}

	@Test
	void exclusoesQueQuebrariamAIntegridadeSaoRestritas() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"agendamento_id", agendamentoAna);
		Long avulsa = lancamento("cliente_id", clienteAna);
		Long recorrente = recorrente(ana, catDespesaAna);
		lancamento("tipo", "DESPESA", "categoria_id", catDespesaAna, "despesa_recorrente_id", recorrente,
				"competencia", DATA.withDayOfMonth(1));
		Long estorno = estorno(ana, receita);
		historico(ana, avulsa, "CRIACAO", null, "PENDENTE", null);

		rejeitaPor("fk_lancamento_agendamento", () -> jdbc.update("DELETE FROM agendamento WHERE id = ?", agendamentoAna));
		// A cliente também é referenciada por agendamento: basta que a exclusão seja recusada
		rejeita(() -> jdbc.update("DELETE FROM cliente WHERE id = ?", clienteAna));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM cliente WHERE id = ?", Integer.class, clienteAna)).isEqualTo(1);
		rejeitaPor("fk_lancamento_categoria", () -> jdbc.update("DELETE FROM categoria_financeira WHERE id = ?", catReceitaAna));
		rejeitaPor("fk_lancamento_recorrente", () -> jdbc.update("DELETE FROM despesa_recorrente WHERE id = ?", recorrente));
		rejeitaPor("fk_lancamento_origem", () -> jdbc.update("DELETE FROM lancamento_financeiro WHERE id = ?", receita));
		rejeitaPor("fk_historico_lancamento", () -> jdbc.update("DELETE FROM lancamento_financeiro WHERE id = ?", avulsa));
		assertThat(estorno).isNotNull();
	}

	// ------------------------------------------------------------------ categorias

	@Test
	void categoriaAceitaSomenteReceitaOuDespesaENomeAparado() {
		rejeitaPor("ck_categoria_tipo", () -> categoria(ana, "Estorno", "ESTORNO"));
		rejeitaPor("ck_categoria_nome", () -> categoria(ana, " Com espaço", "RECEITA"));
		rejeitaPor("ck_categoria_nome", () -> categoria(ana, "Com espaço ", "RECEITA"));
		rejeitaPor("ck_categoria_nome", () -> categoria(ana, "", "RECEITA"));
		assertThat(categoria(ana, "Produtos", "RECEITA")).isNotNull();
		assertThat(categoria(ana, "Material", "DESPESA")).isNotNull();
	}

	@Test
	void nomeDeCategoriaEhUnicoPorUsuariaETipoSemDiferenciarCaixa() {
		rejeitaPor("uk_categoria_nome_tipo", () -> categoria(ana, "SERVIÇOS", "RECEITA"));
		rejeitaPor("uk_categoria_nome_tipo", () -> categoria(ana, "serviços", "RECEITA"));
		// Mesmo nome em outro tipo e em outra usuária é permitido
		assertThat(categoria(ana, "Serviços", "DESPESA")).isNotNull();
		assertThat(categoria(bia, "Material", "RECEITA")).isNotNull();
	}

	@Test
	void tipoDeCategoriaSoPodeMudarEnquantoNaoHouverUso() {
		Long livre = categoria(ana, "Livre", "RECEITA");
		assertThat(jdbc.update("UPDATE categoria_financeira SET tipo = 'DESPESA' WHERE id = ?", livre)).isEqualTo(1);

		lancamento();
		rejeitaPor("fk_lancamento_categoria",
				() -> jdbc.update("UPDATE categoria_financeira SET tipo = 'DESPESA' WHERE id = ?", catReceitaAna));

		Long usadaPorRecorrente = categoria(ana, "Internet", "DESPESA");
		recorrente(ana, usadaPorRecorrente);
		rejeitaPor("fk_recorrente_categoria",
				() -> jdbc.update("UPDATE categoria_financeira SET tipo = 'RECEITA' WHERE id = ?", usadaPorRecorrente));
	}

	@Test
	void tipoDoLancamentoPrecisaCoincidirComOTipoDaCategoria() {
		rejeitaPor("fk_lancamento_categoria", () -> lancamento("tipo", "RECEITA", "categoria_id", catDespesaAna));
		rejeitaPor("fk_lancamento_categoria", () -> lancamento("tipo", "DESPESA", "categoria_id", catReceitaAna));
		assertThat(lancamento("tipo", "DESPESA", "categoria_id", catDespesaAna)).isNotNull();
		rejeitaPor("fk_recorrente_categoria", () -> recorrente(ana, catReceitaAna));
	}

	// ------------------------------------------------------------------ tipos, status e pagamento

	@Test
	void tiposEStatusValidosSaoAceitosEInvalidosRejeitados() {
		assertThat(lancamento("tipo", "RECEITA")).isNotNull();
		assertThat(lancamento("tipo", "DESPESA", "categoria_id", catDespesaAna)).isNotNull();
		assertThat(lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX")).isNotNull();
		assertThat(lancamento("status", "CANCELADO", "data_cancelamento", "2026-12-20 10:00:00-03")).isNotNull();
		rejeitaPor("ck_lancamento_tipo", () -> lancamento("tipo", "OUTRO"));
		rejeitaPor("ck_lancamento_status", () -> lancamento("status", "ESTORNADO"));
		rejeitaPor("ck_lancamento_status", () -> lancamento("status", "pendente"));
	}

	@Test
	void formasDePagamentoValidasSaoAceitasEInvalidasRejeitadas() {
		for (String forma : List.of("PIX", "DINHEIRO", "CARTAO_DEBITO", "CARTAO_CREDITO", "TRANSFERENCIA")) {
			assertThat(lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", forma)).isNotNull();
		}
		rejeitaPor("ck_lancamento_forma_pagamento",
				() -> lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "BOLETO"));
	}

	@Test
	void valorPrecisaSerPositivoELimitadoANumeric10x2() {
		rejeitaPor("ck_lancamento_valor_positivo", () -> lancamento("valor", BigDecimal.ZERO));
		rejeitaPor("ck_lancamento_valor_positivo", () -> lancamento("valor", new BigDecimal("-1.00")));
		assertThat(lancamento("valor", new BigDecimal("0.01"))).isNotNull();
		assertThat(lancamento("valor", new BigDecimal("99999999.99"))).isNotNull();
		assertThatThrownBy(() -> lancamento("valor", new BigDecimal("100000000.00")))
				.isInstanceOf(DataIntegrityViolationException.class);
		rejeitaPor("ck_recorrente_valor_positivo", () -> recorrente("valor", BigDecimal.ZERO));
	}

	@Test
	void descricaoEObservacoesSeguemOsLimites() {
		rejeitaPor("ck_lancamento_descricao", () -> lancamento("descricao", " Espaço"));
		rejeitaPor("ck_lancamento_descricao", () -> lancamento("descricao", ""));
		assertThatThrownBy(() -> lancamento("descricao", "x".repeat(151)))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThat(lancamento("observacoes", "x".repeat(1000))).isNotNull();
		rejeitaPor("ck_lancamento_observacoes", () -> lancamento("observacoes", "x".repeat(1001)));
	}

	@Test
	void pagamentoExigeDataEFormaJuntasESomenteQuandoPago() {
		rejeitaPor("ck_lancamento_pagamento_data",
				() -> lancamento("status", "PAGO", "forma_pagamento", "PIX"));
		rejeitaPor("ck_lancamento_pagamento_forma",
				() -> lancamento("status", "PAGO", "data_pagamento", DATA));
		rejeitaPor("ck_lancamento_pagamento_data", () -> lancamento("data_pagamento", DATA));
		rejeitaPor("ck_lancamento_pagamento_forma", () -> lancamento("forma_pagamento", "PIX"));
	}

	@Test
	void vencimentoEhObrigatorioEmPendenteEOpcionalEmPagoOuCancelado() {
		rejeitaPor("ck_lancamento_vencimento_pendente", () -> lancamento("data_vencimento", null));
		assertThat(lancamento("data_vencimento", null, "status", "PAGO", "data_pagamento", DATA,
				"forma_pagamento", "PIX")).isNotNull();
		assertThat(lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX")).isNotNull();
		assertThat(lancamento("data_vencimento", null, "status", "CANCELADO",
				"data_cancelamento", "2026-12-20 10:00:00-03")).isNotNull();
	}

	@Test
	void cancelamentoExigeInstanteMasNaoExigeMotivo() {
		rejeitaPor("ck_lancamento_cancelamento_data", () -> lancamento("status", "CANCELADO"));
		rejeitaPor("ck_lancamento_cancelamento_data",
				() -> lancamento("data_cancelamento", "2026-12-20 10:00:00-03"));
		// Sem motivo e com motivo: ambos válidos
		assertThat(lancamento("status", "CANCELADO", "data_cancelamento", "2026-12-20 10:00:00-03")).isNotNull();
		assertThat(lancamento("status", "CANCELADO", "data_cancelamento", "2026-12-20 10:00:00-03",
				"motivo_cancelamento", "Cliente desistiu")).isNotNull();
		rejeitaPor("ck_lancamento_cancelamento_motivo", () -> lancamento("motivo_cancelamento", "Sem status"));
	}

	// ------------------------------------------------------------------ referências por tipo

	@Test
	void despesaNaoReferenciaClienteNemAgendamento() {
		rejeitaPor("ck_lancamento_agendamento_receita", () -> lancamento("tipo", "DESPESA",
				"categoria_id", catDespesaAna, "agendamento_id", agendamentoAna));
		rejeitaPor("ck_lancamento_cliente_receita", () -> lancamento("tipo", "DESPESA",
				"categoria_id", catDespesaAna, "cliente_id", clienteAna));
	}

	@Test
	void receitaReferenciaAgendamentoOuClienteAvulsoMasNaoOsDois() {
		assertThat(lancamento("agendamento_id", agendamentoAna)).isNotNull();
		assertThat(lancamento("cliente_id", clienteAna)).isNotNull();
		rejeitaPor("ck_lancamento_cliente_receita",
				() -> lancamento("agendamento_id", agendamentoAna, "cliente_id", clienteAna));
	}

	@Test
	void categoriaEObrigatoriaForaDoEstorno() {
		rejeitaPor("ck_lancamento_categoria_estorno", () -> lancamento("categoria_id", null));
		rejeitaPor("ck_lancamento_categoria_estorno", () -> lancamento("tipo", "DESPESA", "categoria_id", null));
	}

	@Test
	void multiplosPagamentosParciaisDoMesmoAgendamentoSaoPermitidos() {
		for (int i = 0; i < 3; i++) {
			assertThat(lancamento("agendamento_id", agendamentoAna, "status", "PAGO", "data_pagamento", DATA,
					"forma_pagamento", i == 0 ? "PIX" : "DINHEIRO", "valor", new BigDecimal("30.00"),
					"chave_idempotencia", UUID.randomUUID())).isNotNull();
		}
		assertThat(jdbc.queryForObject(
				"SELECT sum(valor) FROM lancamento_financeiro WHERE agendamento_id = ?", BigDecimal.class,
				agendamentoAna)).isEqualByComparingTo("90.00");
	}

	// ------------------------------------------------------------------ estornos e correções

	@Test
	void estornoValidoEParcialOuTotalComFormaDePagamentoIndependente() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"agendamento_id", agendamentoAna, "valor", new BigDecimal("100.00"));
		Long parcial = estorno(ana, receita, "valor", new BigDecimal("40.00"), "forma_pagamento", "DINHEIRO");
		Long restante = estorno(ana, receita, "valor", new BigDecimal("60.00"), "forma_pagamento", "CARTAO_DEBITO");

		var linha = jdbc.queryForMap("SELECT * FROM lancamento_financeiro WHERE id = ?", parcial);
		assertThat(linha.get("status")).isEqualTo("PAGO");
		assertThat(linha.get("forma_pagamento")).isEqualTo("DINHEIRO");
		// O estorno não duplica categoria, agendamento nem cliente: tudo vem da origem
		assertThat(linha.get("categoria_id")).isNull();
		assertThat(linha.get("agendamento_id")).isNull();
		assertThat(linha.get("cliente_id")).isNull();
		assertThat(linha.get("origem_id")).isEqualTo(receita);
		assertThat(linha.get("tipo_origem")).isEqualTo("RECEITA");
		assertThat(restante).isNotNull();
		assertThat(jdbc.queryForObject("""
				SELECT o.categoria_id = ? AND o.agendamento_id = ? FROM lancamento_financeiro e
				JOIN lancamento_financeiro o ON o.id = e.origem_id AND o.usuario_id = e.usuario_id
				WHERE e.id = ?""", Boolean.class, catReceitaAna, agendamentoAna, parcial)).isTrue();
	}

	@Test
	void estornoPrecisaDeOrigemReceitaSemCategoriaVencimentoOuReferenciasProprias() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX");
		Long despesa = lancamento("tipo", "DESPESA", "categoria_id", catDespesaAna, "status", "PAGO",
				"data_pagamento", DATA, "forma_pagamento", "PIX");
		Long estornoOk = estorno(ana, receita);

		rejeitaPor("ck_lancamento_origem_estorno", () -> lancamentoEstorno("origem_id", null, "tipo_origem", null));
		rejeitaPor("fk_lancamento_origem", () -> estorno(ana, despesa));
		rejeitaPor("fk_lancamento_origem", () -> estorno(ana, estornoOk));
		rejeitaPor("ck_lancamento_tipo_origem", () -> estorno(ana, receita, "tipo_origem", "DESPESA"));
		rejeitaPor("ck_lancamento_categoria_estorno", () -> estorno(ana, receita, "categoria_id", catReceitaAna));
		rejeitaPor("ck_lancamento_estorno", () -> estorno(ana, receita, "data_vencimento", DATA));
		rejeitaPor("ck_lancamento_estorno", () -> estorno(ana, receita, "status", "PENDENTE",
				"data_pagamento", null, "forma_pagamento", null, "data_vencimento", DATA));
		rejeitaPor("ck_lancamento_estorno", () -> estorno(ana, receita, "status", "CANCELADO",
				"data_pagamento", null, "forma_pagamento", null, "data_cancelamento", "2026-12-20 10:00:00-03"));
		// Origem sem tipo_origem é rejeitada
		rejeitaPor("ck_lancamento_tipo_origem", () -> estorno(ana, receita, "tipo_origem", null));
		// Mais de uma restrição recusa estas linhas (somente receita referencia agendamento e cliente)
		rejeita(() -> estorno(ana, receita, "agendamento_id", agendamentoAna));
		rejeita(() -> estorno(ana, receita, "cliente_id", clienteAna));
	}

	@Test
	void somenteEstornoPodeTerOrigem() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX");
		rejeitaPor("ck_lancamento_origem_estorno",
				() -> lancamento("origem_id", receita, "tipo_origem", "RECEITA"));
	}

	@Test
	void receitaCompensatoriaCorrigeUmEstornoPreservandoOOriginal() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"agendamento_id", agendamentoAna);
		Long estorno = estorno(ana, receita);

		// A compensação é uma RECEITA paga, que mantém categoria e agendamento da origem
		Long correcao = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"agendamento_id", agendamentoAna, "corrige_id", estorno, "tipo_corrigido", "ESTORNO");
		assertThat(jdbc.queryForObject("SELECT tipo FROM lancamento_financeiro WHERE id = ?", String.class, correcao))
				.isEqualTo("RECEITA");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_financeiro WHERE id = ? AND tipo = 'ESTORNO'",
				Integer.class, estorno)).isEqualTo(1);

		// Receita avulsa (sem agendamento) também pode ser compensada, mantendo o cliente
		Long avulsa = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"cliente_id", clienteAna);
		Long estornoAvulsa = estorno(ana, avulsa);
		assertThat(lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"cliente_id", clienteAna, "corrige_id", estornoAvulsa, "tipo_corrigido", "ESTORNO")).isNotNull();
	}

	@Test
	void correcaoPrecisaApontarParaEstornoSerReceitaPagaEUnica() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX");
		Long estorno = estorno(ana, receita);
		Object[] pago = { "status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX" };

		// Aponta para uma receita comum, e não para um estorno
		rejeitaPor("fk_lancamento_corrige", () -> lancamento(mais(pago, "corrige_id", receita, "tipo_corrigido", "ESTORNO")));
		rejeitaPor("ck_lancamento_corrige", () -> lancamento(mais(pago, "corrige_id", estorno, "tipo_corrigido", "RECEITA")));
		rejeitaPor("ck_lancamento_corrige", () -> lancamento(mais(pago, "corrige_id", estorno)));
		rejeitaPor("ck_lancamento_corrige", () -> lancamento(mais(pago, "tipo_corrigido", "ESTORNO")));
		// Tipo diferente de RECEITA
		rejeitaPor("ck_lancamento_corrige", () -> lancamento(mais(pago, "tipo", "DESPESA", "categoria_id", catDespesaAna,
				"corrige_id", estorno, "tipo_corrigido", "ESTORNO")));
		// Correção pendente
		rejeitaPor("ck_lancamento_corrige", () -> lancamento("corrige_id", estorno, "tipo_corrigido", "ESTORNO"));

		lancamento(mais(pago, "corrige_id", estorno, "tipo_corrigido", "ESTORNO"));
		rejeitaPor("uk_lancamento_correcao_unica",
				() -> lancamento(mais(pago, "corrige_id", estorno, "tipo_corrigido", "ESTORNO")));
	}

	// ------------------------------------------------------------------ recorrência

	@Test
	void restricoesDaDespesaRecorrente() {
		rejeitaPor("ck_recorrente_dia_vencimento", () -> recorrente("dia_vencimento", 0));
		rejeitaPor("ck_recorrente_dia_vencimento", () -> recorrente("dia_vencimento", 29));
		assertThat(recorrente("dia_vencimento", 1)).isNotNull();
		assertThat(recorrente("dia_vencimento", 28)).isNotNull();
		rejeitaPor("ck_recorrente_antecedencia", () -> recorrente("antecedencia_dias", -1));
		rejeitaPor("ck_recorrente_antecedencia", () -> recorrente("antecedencia_dias", 29));
		assertThat(recorrente("antecedencia_dias", 0)).isNotNull();
		assertThat(recorrente("antecedencia_dias", 28)).isNotNull();
		rejeitaPor("ck_recorrente_competencia_primeiro_dia", () -> recorrente("competencia_inicio", LocalDate.of(2027, 1, 15)));
		rejeitaPor("ck_recorrente_tipo", () -> recorrente("tipo", "RECEITA"));
		rejeitaPor("ck_recorrente_descricao", () -> recorrente("descricao", " Aluguel"));
		rejeitaPor("ck_recorrente_desativacao", () -> recorrente("ativa", false));
		rejeitaPor("ck_recorrente_desativacao", () -> recorrente("data_desativacao", "2026-12-20 10:00:00-03"));
		assertThat(recorrente("ativa", false, "data_desativacao", "2026-12-20 10:00:00-03")).isNotNull();
	}

	@Test
	void competenciaDoLancamentoEPrimeiroDiaEAcompanhaARecorrencia() {
		Long recorrente = recorrente(ana, catDespesaAna);
		Object[] gerada = { "tipo", "DESPESA", "categoria_id", catDespesaAna };
		rejeitaPor("ck_lancamento_competencia_primeiro_dia", () -> lancamento(mais(gerada,
				"despesa_recorrente_id", recorrente, "competencia", LocalDate.of(2027, 1, 10))));
		rejeitaPor("ck_lancamento_recorrencia", () -> lancamento(mais(gerada, "despesa_recorrente_id", recorrente)));
		rejeitaPor("ck_lancamento_recorrencia", () -> lancamento(mais(gerada, "competencia", LocalDate.of(2027, 1, 1))));
		rejeitaPor("ck_lancamento_recorrencia", () -> lancamento("despesa_recorrente_id", recorrente,
				"competencia", LocalDate.of(2027, 1, 1)));
	}

	@Test
	void geracaoDaMesmaCompetenciaEhUnicaEIdempotente() {
		Long r1 = recorrente(ana, catDespesaAna);
		Long r2 = recorrente(ana, catDespesaAna);
		LocalDate janeiro = LocalDate.of(2027, 1, 1);
		Object[] base = { "tipo", "DESPESA", "categoria_id", catDespesaAna };

		lancamento(mais(base, "despesa_recorrente_id", r1, "competencia", janeiro));
		rejeitaPor("uk_lancamento_recorrencia_competencia",
				() -> lancamento(mais(base, "despesa_recorrente_id", r1, "competencia", janeiro)));
		// Outra competência, outra recorrência e lançamentos sem recorrência não colidem
		lancamento(mais(base, "despesa_recorrente_id", r1, "competencia", LocalDate.of(2027, 2, 1)));
		lancamento(mais(base, "despesa_recorrente_id", r2, "competencia", janeiro));
		lancamento(base);
		lancamento(base);

		// Inserção que ignora o conflito: a segunda execução não gera nada e não aborta a transação
		String gerar = """
				INSERT INTO lancamento_financeiro (usuario_id, tipo, status, categoria_id, despesa_recorrente_id,
				    competencia, descricao, valor, data_vencimento)
				VALUES (?, 'DESPESA', 'PENDENTE', ?, ?, ?, 'Aluguel', 150.00, ?)
				ON CONFLICT (despesa_recorrente_id, competencia) WHERE despesa_recorrente_id IS NOT NULL
				DO NOTHING""";
		LocalDate marco = LocalDate.of(2027, 3, 1);
		assertThat(jdbc.update(gerar, ana, catDespesaAna, r1, marco, LocalDate.of(2027, 3, 10))).isEqualTo(1);
		assertThat(jdbc.update(gerar, ana, catDespesaAna, r1, marco, LocalDate.of(2027, 3, 10))).isZero();
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM lancamento_financeiro WHERE despesa_recorrente_id = ? AND competencia = ?""",
				Integer.class, r1, marco)).isEqualTo(1);
	}

	// ------------------------------------------------------------------ idempotência

	@Test
	void chaveDeIdempotenciaEhUnicaPorUsuariaENulosNaoColidem() {
		UUID chave = UUID.randomUUID();
		lancamento("chave_idempotencia", chave);
		rejeitaPor("uk_lancamento_idempotencia", () -> lancamento("chave_idempotencia", chave));
		// Outra usuária pode usar a mesma chave
		lancamento("usuario_id", bia, "categoria_id", catReceitaBia, "chave_idempotencia", chave);
		// Pagamentos distintos têm chaves distintas; sem chave, nada colide
		lancamento("chave_idempotencia", UUID.randomUUID());
		lancamento();
		lancamento();
		assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM lancamento_financeiro WHERE usuario_id = ? AND chave_idempotencia IS NULL",
				Integer.class, ana)).isEqualTo(2);
	}

	// ------------------------------------------------------------------ histórico

	@Test
	void historicoAceitaCriacaoTransicaoEEdicaoComSeusCampos() {
		Long lanc = lancamento();
		historico(ana, lanc, "CRIACAO", null, "PENDENTE", null);
		historico(ana, lanc, "TRANSICAO_STATUS", "PENDENTE", "PAGO", null);
		historico(ana, lanc, "TRANSICAO_STATUS", "PENDENTE", "CANCELADO", null);
		historico(ana, lanc, "EDICAO", "PENDENTE", "PENDENTE", "{\"valor\": {\"de\": 10, \"para\": 20}}");

		var linha = jdbc.queryForMap("""
				SELECT * FROM lancamento_status_historico WHERE tipo_evento = 'CRIACAO' AND lancamento_id = ?""", lanc);
		assertThat(linha.get("motivo")).isNull();
		assertThat(linha.get("alteracoes")).isNull();
		assertThat(linha.get("data_alteracao")).isNotNull();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico WHERE lancamento_id = ?",
				Integer.class, lanc)).isEqualTo(4);
	}

	@Test
	void historicoRejeitaCombinacoesInvalidas() {
		Long lanc = lancamento();
		rejeitaPor("ck_historico_tipo_evento", () -> historico(ana, lanc, "EXCLUSAO", null, "PENDENTE", null));
		rejeitaPor("ck_historico_status_novo", () -> historico(ana, lanc, "CRIACAO", null, "ESTORNADO", null));
		rejeitaPor("ck_historico_status_anterior", () -> historico(ana, lanc, "TRANSICAO_STATUS", "X", "PAGO", null));
		rejeitaPor("ck_historico_criacao", () -> historico(ana, lanc, "CRIACAO", "PENDENTE", "PENDENTE", null));
		rejeitaPor("ck_historico_transicao", () -> historico(ana, lanc, "TRANSICAO_STATUS", null, "PAGO", null));
		rejeitaPor("ck_historico_transicao", () -> historico(ana, lanc, "TRANSICAO_STATUS", "PAGO", "PAGO", null));
		rejeitaPor("ck_historico_edicao", () -> historico(ana, lanc, "EDICAO", "PENDENTE", "PAGO", "{}"));
		rejeitaPor("ck_historico_alteracoes", () -> historico(ana, lanc, "EDICAO", "PENDENTE", "PENDENTE", null));
		rejeitaPor("ck_historico_alteracoes", () -> historico(ana, lanc, "CRIACAO", null, "PENDENTE", "{}"));
		rejeitaPor("ck_historico_origem", () -> jdbc.update("""
				INSERT INTO lancamento_status_historico (usuario_id, lancamento_id, tipo_evento, status_novo, origem)
				VALUES (?, ?, 'CRIACAO', 'PENDENTE', 'SISTEMA')""", ana, lanc));
	}

	@Test
	void historicoAceitaAsOrigensDoFluxoFinanceiro() {
		Long lanc = lancamento();
		for (String origem : List.of("USUARIO", "GERACAO_RECORRENCIA", "CANCELAMENTO_AGENDAMENTO")) {
			jdbc.update("""
					INSERT INTO lancamento_status_historico (usuario_id, lancamento_id, tipo_evento, status_novo, origem)
					VALUES (?, ?, 'CRIACAO', 'PENDENTE', ?)""", ana, lanc, origem);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM lancamento_status_historico WHERE lancamento_id = ?",
				Integer.class, lanc)).isEqualTo(3);
	}

	// ------------------------------------------------------------------ compatibilidade

	@Test
	void limpezaNaOrdemDeDependenciaFuncionaSemTriggers() {
		Long receita = lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX",
				"agendamento_id", agendamentoAna);
		Long estorno = estorno(ana, receita);
		lancamento("status", "PAGO", "data_pagamento", DATA, "forma_pagamento", "PIX", "agendamento_id",
				agendamentoAna, "corrige_id", estorno, "tipo_corrigido", "ESTORNO");
		historico(ana, receita, "CRIACAO", null, "PENDENTE", null);
		recorrente(ana, catDespesaAna);

		// O mesmo DELETE em uma única instrução remove a cadeia autorreferente
		assertThat(jdbc.update("DELETE FROM lancamento_status_historico WHERE usuario_id = ?", ana)).isEqualTo(1);
		assertThat(jdbc.update("DELETE FROM lancamento_financeiro WHERE usuario_id = ?", ana)).isEqualTo(3);
		assertThat(jdbc.update("DELETE FROM despesa_recorrente WHERE usuario_id = ?", ana)).isEqualTo(1);
		assertThat(jdbc.update("DELETE FROM categoria_financeira WHERE usuario_id = ?", ana)).isEqualTo(2);
		assertThat(jdbc.update("DELETE FROM agendamento WHERE usuario_id = ?", ana)).isEqualTo(1);
		assertThat(jdbc.update("DELETE FROM cliente WHERE usuario_id = ?", ana)).isEqualTo(1);
	}

	// ------------------------------------------------------------------ apoio

	private void rejeitaPor(String restricao, ThrowingCallable acao) {
		assertThatThrownBy(acao).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining(restricao);
	}

	private void rejeita(ThrowingCallable acao) {
		assertThatThrownBy(acao).isInstanceOf(DataIntegrityViolationException.class);
	}

	private List<String> nomes(String sql) {
		return jdbc.queryForList(sql, String.class);
	}

	private String definicaoIndice(String nome) {
		return jdbc.queryForObject(
				"SELECT indexdef FROM pg_indexes WHERE schemaname = current_schema() AND indexname = ?",
				String.class, nome);
	}

	private String tipoDaColuna(String tabela, String coluna) {
		return jdbc.queryForObject("""
				SELECT data_type FROM information_schema.columns
				WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?""",
				String.class, tabela, coluna);
	}

	private static Object[] mais(Object[] base, Object... extras) {
		Object[] todos = new Object[base.length + extras.length];
		System.arraycopy(base, 0, todos, 0, base.length);
		System.arraycopy(extras, 0, todos, base.length, extras.length);
		return todos;
	}

	private Long usuario() {
		Long id = jdbc.queryForObject("""
				INSERT INTO usuario (nome, email, senha_hash) VALUES ('Teste', ?, 'hash') RETURNING id
				""", Long.class, UUID.randomUUID() + "@exemplo.com");
		usuarios.add(id);
		return id;
	}

	private Long categoria(Long dona, String nome, String tipo) {
		return inserir("categoria_financeira", "usuario_id", dona, "nome", nome, "tipo", tipo);
	}

	private Long recorrente(Long dona, Long categoriaId) {
		return inserir("despesa_recorrente", "usuario_id", dona, "categoria_id", categoriaId,
				"descricao", "Aluguel", "valor", new BigDecimal("150.00"), "dia_vencimento", 10,
				"competencia_inicio", LocalDate.of(2027, 1, 1));
	}

	/** Recorrência da Ana, com campos sobrescritos (valor nulo omite a coluna). */
	private Long recorrente(Object... campos) {
		Map<String, Object> colunas = new LinkedHashMap<>();
		colunas.put("usuario_id", ana);
		colunas.put("categoria_id", catDespesaAna);
		colunas.put("descricao", "Aluguel");
		colunas.put("valor", new BigDecimal("150.00"));
		colunas.put("dia_vencimento", 10);
		colunas.put("competencia_inicio", LocalDate.of(2027, 1, 1));
		return inserirMapa("despesa_recorrente", colunas, campos);
	}

	/** Receita pendente da Ana por padrão; os pares nome/valor sobrescrevem (valor nulo omite a coluna). */
	private Long lancamento(Object... campos) {
		Map<String, Object> colunas = new LinkedHashMap<>();
		colunas.put("usuario_id", ana);
		colunas.put("tipo", "RECEITA");
		colunas.put("status", "PENDENTE");
		colunas.put("categoria_id", catReceitaAna);
		colunas.put("descricao", "Atendimento");
		colunas.put("valor", new BigDecimal("100.00"));
		colunas.put("data_vencimento", DATA);
		return inserirMapa("lancamento_financeiro", colunas, campos);
	}

	/** Estorno pago apontando para a receita informada. */
	private Long estorno(Long dona, Long origem, Object... campos) {
		return lancamentoEstorno(mais(new Object[] { "usuario_id", dona, "origem_id", origem, "tipo_origem", "RECEITA" },
				campos));
	}

	private Long lancamentoEstorno(Object... campos) {
		Map<String, Object> colunas = new LinkedHashMap<>();
		colunas.put("usuario_id", ana);
		colunas.put("tipo", "ESTORNO");
		colunas.put("status", "PAGO");
		colunas.put("descricao", "Estorno");
		colunas.put("valor", new BigDecimal("10.00"));
		colunas.put("data_pagamento", DATA);
		colunas.put("forma_pagamento", "PIX");
		return inserirMapa("lancamento_financeiro", colunas, campos);
	}

	private void historico(Long dona, Long lancamentoId, String evento, String anterior, String novo,
			String alteracoes) {
		jdbc.update("""
				INSERT INTO lancamento_status_historico
				    (usuario_id, lancamento_id, tipo_evento, status_anterior, status_novo, alteracoes, origem)
				VALUES (?, ?, ?, ?, ?, ?::jsonb, 'USUARIO')""", dona, lancamentoId, evento, anterior, novo,
				alteracoes);
	}

	private Long inserir(String tabela, Object... campos) {
		return inserirMapa(tabela, new LinkedHashMap<>(), campos);
	}

	private Long inserirMapa(String tabela, Map<String, Object> colunas, Object[] sobrescritas) {
		for (int i = 0; i < sobrescritas.length; i += 2) {
			colunas.put((String) sobrescritas[i], sobrescritas[i + 1]);
		}
		colunas.values().removeIf(valor -> valor == null);
		String nomes = String.join(", ", colunas.keySet());
		String marcadores = String.join(", ", colunas.keySet().stream().map(c -> tipoDoMarcador(c)).toList());
		return jdbc.queryForObject("INSERT INTO " + tabela + " (" + nomes + ") VALUES (" + marcadores
				+ ") RETURNING id", Long.class, colunas.values().toArray());
	}

	// Colunas de instante chegam como texto ISO e precisam de conversão explícita
	private static String tipoDoMarcador(String coluna) {
		return switch (coluna) {
			case "data_hora_inicio", "data_cancelamento", "data_desativacao" -> "?::timestamptz";
			default -> "?";
		};
	}

}
