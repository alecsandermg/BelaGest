package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.belagest.BelaGest.financeiro.RelatorioFinanceiroService.Vencimento;
import com.belagest.BelaGest.financeiro.dto.CategoriaRelatorioResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoRequest;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PaginaResponse;
import com.belagest.BelaGest.financeiro.dto.RelatorioCategoriasResponse;
import com.belagest.BelaGest.financeiro.dto.ResumoFinanceiroResponse;

/** Resumo, categorias, a receber / a pagar e ordenação da listagem, em PostgreSQL real. */
class RelatorioFinanceiroIT extends EstornoITBase {

	@Autowired
	private RelatorioFinanceiroService relatorios;

	private Long receitaProdutos;

	private LancamentoResponse criar(LancamentoRequest r) {
		return service.criar(r, UUID.randomUUID()).lancamento();
	}

	private LancamentoRequest comVencimento(LancamentoRequest r, LocalDate vencimento) {
		return comData(r, vencimento, null);
	}

	private LancamentoRequest pagaEm(LancamentoRequest r, LocalDate data) {
		return comData(r, null, data);
	}

	/**
	 * Cenário da Ana: receitas pagas 100 (Serviços, hoje) e 50 (Produtos, hoje) e 30 (Serviços, há 60 dias);
	 * despesa paga 40; estorno de 20 sobre a receita de 100; pendentes e uma receita cancelada.
	 */
	private Long montarCenario() {
		receitaProdutos = categoria(ana, "Produtos", "RECEITA", true);
		Long servicos100 = criar(receitaPaga("100.00")).id();
		criar(comCategoria(receitaPaga("50.00"), receitaProdutos));
		criar(pagaEm(receitaPaga("30.00"), hoje().minusDays(60)));
		criar(despesaPaga("40.00"));
		estornar(servicos100, "20.00");

		criar(comVencimento(receitaPendente("25.00"), hoje().minusDays(1)));
		criar(comVencimento(receitaPendente("15.00"), hoje()));
		criar(comVencimento(despesaPendente("60.00"), hoje().plusDays(5)));
		criar(comVencimento(despesaPendente("10.00"), hoje().minusDays(1)));
		Long cancelada = criar(receitaPendente("70.00")).id();
		service.cancelar(cancelada, null);
		return servicos100;
	}

	// ------------------------------------------------------------------ resumo

	@Test
	void resumoSeparaReceitaBrutaDespesasEstornosEResultadoLiquido() {
		montarCenario();

		ResumoFinanceiroResponse r = relatorios.resumo(null, null);

		assertThat(r.inicio()).isEqualTo(hoje().withDayOfMonth(1));
		assertThat(r.fim()).isEqualTo(hoje().withDayOfMonth(hoje().lengthOfMonth()));
		assertThat(r.receitaBruta()).isEqualByComparingTo("150.00"); // não desconta o estorno
		assertThat(r.despesasOperacionais()).isEqualByComparingTo("40.00"); // estorno não é despesa
		assertThat(r.estornos()).isEqualByComparingTo("20.00");
		assertThat(r.resultadoLiquido()).isEqualByComparingTo("90.00"); // 150 - 40 - 20
	}

	@Test
	void pendentesECanceladosNaoEntramNosTotaisPagosEOsPendentesSaoReportadosAParte() {
		montarCenario();

		ResumoFinanceiroResponse r = relatorios.resumo(null, null);

		assertThat(r.aReceberPendente()).isEqualByComparingTo("40.00"); // 25 + 15; a cancelada de 70 fica fora
		assertThat(r.aPagarPendente()).isEqualByComparingTo("70.00");
		assertThat(r.aReceberVencido()).isEqualByComparingTo("25.00");
		assertThat(r.aPagarVencido()).isEqualByComparingTo("10.00");
	}

	@Test
	void resumoRespeitaOPeriodoPelaDataDePagamento() {
		montarCenario();

		ResumoFinanceiroResponse antigo = relatorios.resumo(hoje().minusDays(90), hoje().minusDays(50));
		ResumoFinanceiroResponse soHoje = relatorios.resumo(hoje(), hoje());

		assertThat(antigo.receitaBruta()).isEqualByComparingTo("30.00");
		assertThat(antigo.despesasOperacionais()).isEqualByComparingTo("0");
		assertThat(antigo.estornos()).isEqualByComparingTo("0");
		assertThat(antigo.resultadoLiquido()).isEqualByComparingTo("30.00");
		assertThat(soHoje.receitaBruta()).isEqualByComparingTo("150.00");
		assertThat(soHoje.resultadoLiquido()).isEqualByComparingTo("90.00");
	}

	@Test
	void estornoContaNaDataDoEstornoENaDaReceitaOriginal() {
		Long receita = criar(pagaEm(receitaPaga("100.00"), hoje().minusDays(60))).id();
		estornar(receita, "40.00"); // estorno hoje

		ResumoFinanceiroResponse mesAtual = relatorios.resumo(null, null);
		ResumoFinanceiroResponse mesDaReceita = relatorios.resumo(hoje().minusDays(61), hoje().minusDays(59));

		assertThat(mesAtual.receitaBruta()).isEqualByComparingTo("0");
		assertThat(mesAtual.estornos()).isEqualByComparingTo("40.00");
		assertThat(mesAtual.resultadoLiquido()).isEqualByComparingTo("-40.00");
		assertThat(mesDaReceita.receitaBruta()).isEqualByComparingTo("100.00");
		assertThat(mesDaReceita.estornos()).isEqualByComparingTo("0");
	}

	@Test
	void resumoEhIsoladoPorUsuaria() {
		montarCenario();
		autenticarComo(bia);
		criar(comCategoria(receitaPaga("999.00"), receitaBia));

		ResumoFinanceiroResponse daBia = relatorios.resumo(null, null);
		autenticarComo(ana);
		ResumoFinanceiroResponse daAna = relatorios.resumo(null, null);

		assertThat(daBia.receitaBruta()).isEqualByComparingTo("999.00");
		assertThat(daBia.estornos()).isEqualByComparingTo("0");
		assertThat(daBia.aReceberPendente()).isEqualByComparingTo("0");
		assertThat(daAna.receitaBruta()).isEqualByComparingTo("150.00");
	}

	@Test
	void periodosInvalidosSaoRejeitados() {
		assertThatThrownBy(() -> relatorios.resumo(hoje(), hoje().minusDays(1)))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> relatorios.resumo(hoje(), null)).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> relatorios.categorias(null, hoje())).isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> relatorios.resumo(hoje().minusDays(366), hoje()))
				.isInstanceOf(LancamentoInvalidoException.class).hasMessageContaining("366");

		// 366 dias corridos (inclusivo) é o máximo aceito
		assertThat(relatorios.resumo(hoje().minusDays(365), hoje()).inicio()).isEqualTo(hoje().minusDays(365));
	}

	// ------------------------------------------------------------------ categorias

	@Test
	void categoriasAgrupamPorTipoEAtribuemEstornosACategoriaDaReceitaOriginal() {
		montarCenario();

		RelatorioCategoriasResponse r = relatorios.categorias(null, null);

		assertThat(r.categorias()).extracting(CategoriaRelatorioResponse::categoriaNome, c -> c.tipo().name())
				.containsExactly(org.assertj.core.groups.Tuple.tuple("Produtos", "RECEITA"),
						org.assertj.core.groups.Tuple.tuple("Serviços", "RECEITA"),
						org.assertj.core.groups.Tuple.tuple("Aluguel", "DESPESA"));
		CategoriaRelatorioResponse servicos = r.categorias().get(1);
		assertThat(servicos.categoriaId()).isEqualTo(receitaAna);
		assertThat(servicos.totalPago()).isEqualByComparingTo("100.00");
		assertThat(servicos.estornos()).isEqualByComparingTo("20.00");
		assertThat(servicos.resultado()).isEqualByComparingTo("80.00");
		assertThat(r.categorias().get(0).estornos()).isEqualByComparingTo("0");
		assertThat(r.categorias().get(0).totalPago()).isEqualByComparingTo("50.00");
		CategoriaRelatorioResponse aluguel = r.categorias().get(2);
		assertThat(aluguel.totalPago()).isEqualByComparingTo("40.00");
		assertThat(aluguel.estornos()).isEqualByComparingTo("0");
		// Não existe categoria de estorno e o período antigo traz só a receita antiga
		assertThat(relatorios.categorias(hoje().minusDays(90), hoje().minusDays(50)).categorias())
				.singleElement().satisfies(c -> assertThat(c.totalPago()).isEqualByComparingTo("30.00"));
	}

	@Test
	void estornoDeOutroPeriodoApareceNaCategoriaDaReceitaOriginal() {
		Long receita = criar(pagaEm(receitaPaga("100.00"), hoje().minusDays(60))).id();
		estornar(receita, "40.00");

		CategoriaRelatorioResponse c = relatorios.categorias(null, null).categorias().get(0);

		assertThat(c.categoriaId()).isEqualTo(receitaAna);
		assertThat(c.totalPago()).isEqualByComparingTo("0");
		assertThat(c.estornos()).isEqualByComparingTo("40.00");
		assertThat(c.resultado()).isEqualByComparingTo("-40.00");
	}

	@Test
	void categoriasSaoIsoladasPorUsuaria() {
		montarCenario();
		autenticarComo(bia);
		criar(comCategoria(receitaPaga("999.00"), receitaBia));

		RelatorioCategoriasResponse daBia = relatorios.categorias(null, null);

		assertThat(daBia.categorias()).singleElement().satisfies(c -> {
			assertThat(c.categoriaId()).isEqualTo(receitaBia);
			assertThat(c.totalPago()).isEqualByComparingTo("999.00");
		});
	}

	// ------------------------------------------------------------------ a receber / a pagar

	@Test
	void aReceberEAPagarSeparamVencidosHojeEFuturosApenasPendentes() {
		montarCenario();
		LancamentoResponse futura = criar(comCliente(comVencimento(receitaPendente("33.00"), hoje().plusDays(3)),
				clienteAna.getId()));

		PaginaResponse<LancamentoResponse> vencidas = relatorios.pendentes(TipoLancamento.RECEITA, Vencimento.VENCIDO,
				null, null, 0, 20, null, null);
		PaginaResponse<LancamentoResponse> hoje = relatorios.pendentes(TipoLancamento.RECEITA, Vencimento.HOJE,
				null, null, 0, 20, null, null);
		PaginaResponse<LancamentoResponse> futuras = relatorios.pendentes(TipoLancamento.RECEITA, Vencimento.FUTURO,
				null, null, 0, 20, null, null);
		PaginaResponse<LancamentoResponse> todas = relatorios.pendentes(TipoLancamento.RECEITA, null, null, null, 0,
				20, null, null);
		PaginaResponse<LancamentoResponse> pagar = relatorios.pendentes(TipoLancamento.DESPESA, null, null, null, 0,
				20, null, null);

		assertThat(vencidas.conteudo()).extracting(LancamentoResponse::valor).singleElement()
				.satisfies(v -> assertThat(v).isEqualByComparingTo("25.00"));
		assertThat(hoje.conteudo()).extracting(LancamentoResponse::valor).singleElement()
				.satisfies(v -> assertThat(v).isEqualByComparingTo("15.00"));
		assertThat(futuras.conteudo()).singleElement().satisfies(l -> {
			assertThat(l.id()).isEqualTo(futura.id());
			assertThat(l.clienteNome()).isEqualTo("Carla");
			assertThat(l.categoriaNome()).isEqualTo("Serviços");
			assertThat(l.dataVencimento()).isEqualTo(hoje().plusDays(3));
		});
		assertThat(todas.totalElementos()).isEqualTo(3); // cancelada e pagas ficam de fora
		assertThat(todas.conteudo()).extracting(LancamentoResponse::dataVencimento)
				.isSortedAccordingTo(java.util.Comparator.naturalOrder()); // mais atrasado primeiro
		assertThat(pagar.conteudo()).extracting(LancamentoResponse::tipo).containsOnly(TipoLancamento.DESPESA);
		assertThat(pagar.totalElementos()).isEqualTo(2);
	}

	@Test
	void aReceberPaginaEValidaTamanhoEIsolaUsuarias() {
		montarCenario();
		autenticarComo(bia);
		criar(comVencimento(comCategoria(receitaPendente("1.00"), receitaBia), hoje().minusDays(9)));
		autenticarComo(ana);

		PaginaResponse<LancamentoResponse> p0 = relatorios.pendentes(TipoLancamento.RECEITA, null, null, null, 0, 1,
				null, null);
		PaginaResponse<LancamentoResponse> p1 = relatorios.pendentes(TipoLancamento.RECEITA, null, null, null, 1, 1,
				null, null);

		assertThat(p0.totalElementos()).isEqualTo(2);
		assertThat(p0.totalPaginas()).isEqualTo(2);
		assertThat(p0.conteudo()).hasSize(1);
		assertThat(p1.conteudo()).hasSize(1);
		assertThat(p0.conteudo().get(0).id()).isNotEqualTo(p1.conteudo().get(0).id());
		assertThatThrownBy(() -> relatorios.pendentes(TipoLancamento.RECEITA, null, null, null, 0, 101, null, null))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> relatorios.pendentes(TipoLancamento.RECEITA, null, null, null, -1, 10, null, null))
				.isInstanceOf(LancamentoInvalidoException.class);
	}

	// ------------------------------------------------------------------ histórico

	@Test
	void historicoOrdenaPorListaBrancaEIdentificaEstornosComSuaOrigem() {
		Long receita = criar(receitaPaga("100.00")).id();
		criar(receitaPaga("30.00"));
		criar(receitaPaga("60.00"));
		LancamentoResponse estorno = estornar(receita, "10.00");
		LancamentoFiltro soReceitas = new LancamentoFiltro(TipoLancamento.RECEITA, null, null, null, null, null,
				null, null, null);

		var porValorDesc = service.listar(soReceitas, 0, 10, "valor", "desc").conteudo();
		var porValorAsc = service.listar(soReceitas, 0, 10, "valor", null).conteudo();
		var estornos = service.listar(new LancamentoFiltro(TipoLancamento.ESTORNO, null, null, null, null, null,
				null, null, null), 0, 10).conteudo();

		assertThat(porValorDesc).extracting(LancamentoResponse::valor).map(BigDecimal::intValue)
				.containsExactly(100, 60, 30);
		assertThat(porValorAsc).extracting(LancamentoResponse::valor).map(BigDecimal::intValue)
				.containsExactly(30, 60, 100);
		assertThat(estornos).singleElement().satisfies(e -> {
			assertThat(e.id()).isEqualTo(estorno.id());
			assertThat(e.origemId()).isEqualTo(receita);
			assertThat(e.categoriaId()).isEqualTo(receitaAna);
		});
		for (String invalido : new String[] { "valor; drop table usuario", "usuario_id", "VALOR" }) {
			assertThatThrownBy(() -> service.listar(soReceitas, 0, 10, invalido, "asc")).as(invalido)
					.isInstanceOf(LancamentoInvalidoException.class);
		}
		assertThatThrownBy(() -> service.listar(soReceitas, 0, 10, "valor", "sideways"))
				.isInstanceOf(LancamentoInvalidoException.class);
		assertThatThrownBy(() -> service.listar(soReceitas, 0, 10, null, "asc"))
				.isInstanceOf(LancamentoInvalidoException.class);
	}
}
