package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoAlteracaoConflitanteException;
import com.belagest.BelaGest.servico.ServicoInativoException;
import com.belagest.BelaGest.servico.ServicoService;
import com.belagest.BelaGest.servico.dto.ServicoRequest;

/** Propagação transacional de preço e duração de serviços para os agendamentos ativos. */
class ServicoAgendamentoSincronizacaoIT extends AgendamentoITBase {

	@Autowired
	private ServicoService servicoService;

	private Servico servico;

	@BeforeEach
	void prepararServico() {
		servico = criarServico(ana, "Limpeza", "100.00", 60);
	}

	private ServicoRequest pedido(String preco, int minutos) {
		return new ServicoRequest("Limpeza", null, new BigDecimal(preco), minutos);
	}

	private Long agendar(int dia, int hora) {
		return service.criar(comando(clienteAna, em(dia, hora, 0), servico)).id();
	}

	private Long concluido(int dia, int hora) {
		Long id = agendar(dia, hora);
		service.confirmar(id);
		service.concluir(id);
		return id;
	}

	private Long cancelado(int dia, int hora) {
		Long id = agendar(dia, hora);
		service.cancelar(id, null, java.util.UUID.randomUUID());
		return id;
	}

	private void assertItem(Long agendamentoId, String preco, int minutos) {
		Map<String, Object> item = item(agendamentoId, servico.getId());
		assertThat((BigDecimal) item.get("preco_aplicado")).isEqualByComparingTo(preco);
		assertThat(item.get("duracao_aplicada")).isEqualTo(minutos);
	}

	@Test
	void mudancaDePrecoAtualizaApenasAgendadosEConfirmados() {
		Long agendado = agendar(30, 10);
		Long confirmado = agendar(31, 10);
		service.confirmar(confirmado);
		Long concluido = concluido(32, 10);
		Long cancelado = cancelado(33, 10);

		servicoService.atualizar(servico.getId(), pedido("130.00", 60));

		assertItem(agendado, "130.00", 60);
		assertItem(confirmado, "130.00", 60);
		assertItem(concluido, "100.00", 60);
		assertItem(cancelado, "100.00", 60);
		assertThat(service.buscar(agendado).precoTotal()).isEqualByComparingTo("130.00");
		assertThat(service.buscar(concluido).precoTotal()).isEqualByComparingTo("100.00");
		assertThat(jdbc.queryForObject("SELECT preco FROM servico WHERE id = ?", BigDecimal.class, servico.getId()))
				.isEqualByComparingTo("130.00");
	}

	@Test
	void mudancaDeDuracaoAtualizaApenasAgendadosEConfirmadosEAjustaOTermino() {
		Long agendado = agendar(30, 10);
		Long confirmado = agendar(31, 10);
		service.confirmar(confirmado);
		Long concluido = concluido(32, 10);
		Long cancelado = cancelado(33, 10);

		servicoService.atualizar(servico.getId(), pedido("100.00", 90));

		assertItem(agendado, "100.00", 90);
		assertItem(confirmado, "100.00", 90);
		assertItem(concluido, "100.00", 60);
		assertItem(cancelado, "100.00", 60);
		assertThat(service.buscar(agendado).dataHoraFim()).isEqualTo(em(30, 11, 30));
		assertThat(service.buscar(concluido).dataHoraFim()).isEqualTo(em(32, 11, 0));
	}

	@Test
	void duracaoPodeCrescerSobreVizinhosConcluidosOuCancelados() {
		Long agendado = agendar(30, 10); // 10:00–11:00 → 11:30
		Long concluido = concluido(30, 11);
		Long cancelado = cancelado(30, 12);

		servicoService.atualizar(servico.getId(), pedido("100.00", 90));

		assertItem(agendado, "100.00", 90);
		assertItem(concluido, "100.00", 60);
		assertItem(cancelado, "100.00", 60);
	}

	@Test
	void duracaoMaiorQueCausaSobreposicaoRejeitaTudoAtomicamente() {
		Long primeiro = agendar(30, 10); // 10:00–11:00
		Long segundo = agendar(30, 11); // 11:00–12:00
		Long isolado = agendar(31, 10);
		jdbc.update("UPDATE servico SET descricao = 'original' WHERE id = ?", servico.getId());
		Instantes antes = Instantes.de(jdbc, servico.getId());

		assertThatThrownBy(() -> servicoService.atualizar(servico.getId(),
				new ServicoRequest("Outro nome", "nova", new BigDecimal("250.00"), 90)))
				.isInstanceOfSatisfying(ServicoAlteracaoConflitanteException.class, ex -> {
					assertThat(ex.getAgendamentoIds()).containsExactlyInAnyOrder(primeiro, segundo);
					assertThat(ex.getMessage()).contains(String.valueOf(primeiro), String.valueOf(segundo));
				});

		Map<String, Object> linha = jdbc.queryForMap(
				"SELECT nome, descricao, preco, duracao_minutos FROM servico WHERE id = ?", servico.getId());
		assertThat(linha.get("nome")).isEqualTo("Limpeza");
		assertThat(linha.get("descricao")).isEqualTo("original");
		assertThat((BigDecimal) linha.get("preco")).isEqualByComparingTo("100.00");
		assertThat(linha.get("duracao_minutos")).isEqualTo(60);
		assertThat(Instantes.de(jdbc, servico.getId())).isEqualTo(antes);
		for (Long id : List.of(primeiro, segundo, isolado)) {
			assertItem(id, "100.00", 60);
		}
		assertThat(service.buscar(primeiro).dataHoraFim()).isEqualTo(em(30, 11, 0));
	}

	@Test
	void mudancaApenasDePrecoNaoVerificaSobreposicaoNemAlteraDuracao() {
		Long primeiro = agendar(30, 10);
		Long segundo = agendar(30, 11); // adjacentes

		servicoService.atualizar(servico.getId(), pedido("90.00", 60));

		assertItem(primeiro, "90.00", 60);
		assertItem(segundo, "90.00", 60);
	}

	@Test
	void naoAfetaAgendamentosDeOutrosServicosNemDeOutraUsuaria() {
		Servico outro = criarServico(ana, "Outro", "50.00", 30);
		Servico daBia = criarServico(bia, "Limpeza", "100.00", 60);
		Long comOutro = service.criar(comando(clienteAna, em(30, 10, 0), outro)).id();
		autenticarComo(bia);
		Long deBia = service.criar(comando(clienteBia, em(30, 10, 0), daBia)).id();
		autenticarComo(ana);

		servicoService.atualizar(servico.getId(), pedido("200.00", 120));

		assertThat((BigDecimal) item(comOutro, outro.getId()).get("preco_aplicado")).isEqualByComparingTo("50.00");
		assertThat((BigDecimal) item(deBia, daBia.getId()).get("preco_aplicado")).isEqualByComparingTo("100.00");
		assertThat(item(deBia, daBia.getId()).get("duracao_aplicada")).isEqualTo(60);
	}

	@Test
	void desativarServicoNaoAlteraNemRemoveAgendamentosEImpedeNovosUsos() {
		Long agendado = agendar(30, 10);
		Long concluido = concluido(31, 10);
		long agendamentosAntes = contar("agendamento");

		servicoService.desativar(servico.getId());

		assertThat(contar("agendamento")).isEqualTo(agendamentosAntes);
		assertThat(contar("agendamento_servico")).isEqualTo(2);
		assertItem(agendado, "100.00", 60);
		assertItem(concluido, "100.00", 60);
		assertThat(statusNoBanco(agendado)).isEqualTo("AGENDADO");

		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(40, 10, 0), servico)))
				.isInstanceOf(ServicoInativoException.class);
		Servico outro = criarServico(ana, "Outro", "10.00", 30);
		jdbc.update("UPDATE servico SET ativo = false WHERE id = ?", outro.getId());
		assertThatThrownBy(() -> service.atualizar(agendado,
				new AgendamentoComando(clienteAna.getId(), em(30, 10, 0), List.of(servico.getId(), outro.getId()), null)))
				.isInstanceOf(ServicoInativoException.class);

		// reativar volta a permitir o uso
		servicoService.alterarAtivacao(servico.getId(), true);
		service.criar(comando(clienteAna, em(40, 10, 0), servico));
	}

	private record Instantes(Object criacao, Object atualizacao) {

		static Instantes de(org.springframework.jdbc.core.JdbcTemplate jdbc, Long servicoId) {
			Map<String, Object> m = jdbc.queryForMap(
					"SELECT data_criacao, data_atualizacao FROM servico WHERE id = ?", servicoId);
			return new Instantes(m.get("data_criacao"), m.get("data_atualizacao"));
		}
	}
}
