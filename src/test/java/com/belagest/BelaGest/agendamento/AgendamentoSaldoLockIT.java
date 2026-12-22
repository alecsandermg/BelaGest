package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;

import java.math.BigDecimal;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.belagest.BelaGest.financeiro.integracao.RecebimentosAgendamento;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoPrecoAbaixoDoRecebidoException;
import com.belagest.BelaGest.servico.ServicoService;
import com.belagest.BelaGest.servico.dto.ServicoRequest;
import com.belagest.BelaGest.shared.AgendaBloqueio;

/**
 * O lock da usuária vem antes de qualquer decisão sobre o saldo, e o valor recebido é relido
 * depois dele: um pagamento confirmado enquanto a edição esperava o lock precisa ser visto.
 */
class AgendamentoSaldoLockIT extends SaldoITBase {

	private static final long ESPERA_SEGUNDOS = 15;

	@MockitoSpyBean
	private AgendaBloqueio agendaBloqueio;

	@MockitoSpyBean
	private RecebimentosAgendamento recebimentos;

	@Autowired
	private ServicoService servicoService;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private ExecutorService executor;
	private Servico a; // 100.00
	private Servico b; // 50.00
	private Long agendamento; // 150.00

	@BeforeEach
	void prepararAgendamento() {
		executor = Executors.newFixedThreadPool(2);
		a = criarServico(ana, "A", "100.00", 60);
		b = criarServico(ana, "B", "50.00", 30);
		agendamento = service.criar(comando(clienteAna, em(30, 10, 0), a, b)).id();
	}

	@AfterEach
	void encerrarExecutor() throws InterruptedException {
		executor.shutdownNow();
		executor.awaitTermination(10, TimeUnit.SECONDS);
	}

	private <T> Future<T> comoAna(Callable<T> tarefa) {
		return executor.submit(() -> {
			autenticarComo(ana);
			try {
				return tarefa.call();
			}
			finally {
				SecurityContextHolder.clearContext();
			}
		});
	}

	private boolean aguardarTransacaoBloqueadaNaLinhaDeUsuario() throws InterruptedException {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(ESPERA_SEGUNDOS);
		while (System.nanoTime() < limite) {
			Integer esperando = jdbc.queryForObject("""
					SELECT count(*) FROM pg_stat_activity
					WHERE datname = current_database() AND wait_event_type = 'Lock'
					""", Integer.class);
			if (esperando != null && esperando > 0) {
				return true;
			}
			Thread.sleep(50);
		}
		return false;
	}

	private ServicoRequest preco(Servico servico, String valor) {
		return new ServicoRequest(servico.getNome(), null, new BigDecimal(valor), servico.getDuracaoMinutos());
	}

	// ------------------------------------------------------------------ ordem das chamadas

	@Test
	void edicaoDoAgendamentoAdquireOLockAntesDeConsultarORecebido() {
		org.mockito.Mockito.clearInvocations(agendaBloqueio, recebimentos);

		service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0), a));

		InOrder ordem = inOrder(agendaBloqueio, recebimentos);
		ordem.verify(agendaBloqueio).bloquear(ana.getId());
		ordem.verify(recebimentos).valorLiquidoRecebido(ana.getId(), agendamento);
	}

	@Test
	void mudancaDePrecoDoServicoAdquireOLockAntesDeConsultarORecebido() {
		org.mockito.Mockito.clearInvocations(agendaBloqueio, recebimentos);

		servicoService.atualizar(a.getId(), preco(a, "90.00"));

		InOrder ordem = inOrder(agendaBloqueio, recebimentos);
		ordem.verify(agendaBloqueio).bloquear(ana.getId());
		ordem.verify(recebimentos).valorLiquidoRecebido(ana.getId(), agendamento);
	}

	// ------------------------------------------------------------------ releitura depois do lock

	@Test
	void edicaoQueEsperouOLockEnxergaPagamentoConfirmadoNesseMeioTempo() throws Exception {
		Future<AgendamentoResultado> edicao;

		Boolean bloqueada = new TransactionTemplate(transactionManager).execute(status -> {
			// Esta transação detém o lock da Ana: a edição abaixo fica esperando por ele
			agendaBloqueio.bloquear(ana.getId());
			Future<AgendamentoResultado> futura = comoAna(
					() -> service.atualizar(agendamento, comando(clienteAna, em(30, 10, 0), a)));
			try {
				boolean esperando = aguardarTransacaoBloqueadaNaLinhaDeUsuario();
				assertThat(futura.isDone()).as("a edição deve esperar o lock").isFalse();
				// Pagamento que só passa a existir depois que a edição já começou: 120 > novo total (100)
				receitaPaga(agendamento, "120.00");
				pendente.add(futura);
				return esperando;
			}
			catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		});
		edicao = pendente.get(0);

		assertThat(bloqueada).as("a edição ficou bloqueada no lock do PostgreSQL").isTrue();
		assertThatThrownBy(() -> edicao.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS))
				.isInstanceOf(ExecutionException.class)
				.hasCauseInstanceOf(AgendamentoTotalAbaixoDoRecebidoException.class);
		assertThat(service.buscar(agendamento).precoTotal()).isEqualByComparingTo("150.00");
	}

	@Test
	void mudancaDePrecoQueEsperouOLockEnxergaPagamentoConfirmadoNesseMeioTempo() throws Exception {
		Future<Void> mudanca;

		Boolean bloqueada = new TransactionTemplate(transactionManager).execute(status -> {
			agendaBloqueio.bloquear(ana.getId());
			Future<Void> futura = comoAna(() -> {
				servicoService.atualizar(a.getId(), preco(a, "40.00"));
				return null;
			});
			try {
				boolean esperando = aguardarTransacaoBloqueadaNaLinhaDeUsuario();
				assertThat(futura.isDone()).as("a mudança de preço deve esperar o lock").isFalse();
				// 120 recebidos: total passaria a 40 + 50 = 90
				receitaPaga(agendamento, "120.00");
				pendenteVazia.add(futura);
				return esperando;
			}
			catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		});
		mudanca = pendenteVazia.get(0);

		assertThat(bloqueada).isTrue();
		assertThatThrownBy(() -> mudanca.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS))
				.isInstanceOf(ExecutionException.class)
				.hasCauseInstanceOf(ServicoPrecoAbaixoDoRecebidoException.class);
		assertThat(jdbc.queryForObject("SELECT preco FROM servico WHERE id = ?", BigDecimal.class, a.getId()))
				.isEqualByComparingTo("100.00");
		assertThat((BigDecimal) item(agendamento, a.getId()).get("preco_aplicado")).isEqualByComparingTo("100.00");
	}

	private final java.util.List<Future<AgendamentoResultado>> pendente = new java.util.ArrayList<>();
	private final java.util.List<Future<Void>> pendenteVazia = new java.util.ArrayList<>();
}
