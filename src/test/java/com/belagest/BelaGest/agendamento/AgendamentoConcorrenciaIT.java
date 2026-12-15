package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoService;
import com.belagest.BelaGest.servico.dto.ServicoRequest;
import com.belagest.BelaGest.usuario.Usuario;

/**
 * Concorrência com transações independentes em PostgreSQL real: o lock da linha da usuária
 * (SELECT ... FOR UPDATE) é o que faz a segunda transação esperar e rechecar a disponibilidade.
 */
class AgendamentoConcorrenciaIT extends AgendamentoITBase {

	private static final long ESPERA_SEGUNDOS = 15;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private ServicoService servicoService;

	private ExecutorService executor;
	private Servico hora;

	@BeforeEach
	void prepararConcorrencia() {
		executor = Executors.newFixedThreadPool(8);
		hora = criarServico(ana, "Hora", "100.00", 60);
	}

	@AfterEach
	void encerrarExecutor() throws InterruptedException {
		executor.shutdownNow();
		executor.awaitTermination(10, TimeUnit.SECONDS);
	}

	private <T> Future<T> comoUsuaria(Usuario usuaria, Callable<T> tarefa) {
		return executor.submit(() -> {
			autenticarComo(usuaria);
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
					AND query ILIKE '%usuario%'
					""", Integer.class);
			if (esperando != null && esperando > 0) {
				return true;
			}
			Thread.sleep(50);
		}
		return false;
	}

	@Test
	void segundaTransacaoEsperaOLockERecheckaADisponibilidadeDepoisDoCommit() throws Exception {
		TransactionTemplate transacao = new TransactionTemplate(transactionManager);
		Servico daBia = criarServico(bia, "Hora", "10.00", 60);
		List<Future<AgendamentoResultado>> sobrepostas = new ArrayList<>();

		Boolean bloqueada = transacao.execute(status -> {
			// Primeira transação: cria o agendamento e segue com o lock da Ana até o commit
			service.criar(comando(clienteAna, em(30, 10, 0), hora));

			Future<AgendamentoResultado> sobreposta = comoUsuaria(ana,
					() -> service.criar(comando(clienteAna, em(30, 10, 30), hora)));
			Future<AgendamentoResultado> deOutraUsuaria = comoUsuaria(bia,
					() -> service.criar(comando(clienteBia, em(30, 10, 0), daBia)));
			try {
				// A agenda de outra usuária não espera: o lock é por proprietária
				assertThat(deOutraUsuaria.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS).status())
						.isEqualTo(AgendamentoStatus.AGENDADO);
				boolean esperando = aguardarTransacaoBloqueadaNaLinhaDeUsuario();
				assertThat(sobreposta.isDone()).as("a segunda transação deve esperar o commit da primeira")
						.isFalse();
				sobrepostas.add(sobreposta);
				return esperando;
			}
			catch (InterruptedException | ExecutionException | java.util.concurrent.TimeoutException e) {
				throw new IllegalStateException(e);
			}
		});

		assertThat(bloqueada).as("a segunda transação ficou bloqueada no lock do PostgreSQL").isTrue();
		// Só depois do commit a segunda transação prossegue, recheca e encontra o conflito
		assertThatThrownBy(() -> sobrepostas.get(0).get(ESPERA_SEGUNDOS, TimeUnit.SECONDS))
				.isInstanceOf(ExecutionException.class)
				.hasCauseInstanceOf(AgendamentoSobrepostoException.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento WHERE usuario_id = ?", Integer.class,
				ana.getId())).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento WHERE usuario_id = ?", Integer.class,
				bia.getId())).isEqualTo(1);
	}

	@Test
	void requisicoesSimultaneasParaOMesmoHorarioPermitemApenasUma() throws Exception {
		int tentativas = 6;
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<AgendamentoResultado>> futuros = new ArrayList<>();
		for (int i = 0; i < tentativas; i++) {
			futuros.add(comoUsuaria(ana, () -> {
				largada.await();
				return service.criar(comando(clienteAna, em(30, 10, 0), hora));
			}));
		}
		largada.countDown();

		int sucessos = 0;
		int conflitos = 0;
		for (Future<AgendamentoResultado> futuro : futuros) {
			try {
				futuro.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS);
				sucessos++;
			}
			catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(AgendamentoSobrepostoException.class);
				conflitos++;
			}
		}

		assertThat(sucessos).isEqualTo(1);
		assertThat(conflitos).isEqualTo(tentativas - 1);
		assertThat(contar("agendamento")).isEqualTo(1);
		assertThat(contar("agendamento_servico")).isEqualTo(1);
		assertThat(contar("agendamento_status_historico")).isEqualTo(1);
	}

	@Test
	void horariosAdjacentesSimultaneosSaoTodosAceitos() throws Exception {
		CountDownLatch largada = new CountDownLatch(1);
		List<Future<AgendamentoResultado>> futuros = new ArrayList<>();
		for (int horaInicio = 8; horaInicio < 12; horaInicio++) {
			int inicio = horaInicio;
			futuros.add(comoUsuaria(ana, () -> {
				largada.await();
				return service.criar(comando(clienteAna, em(30, inicio, 0), hora));
			}));
		}
		largada.countDown();
		for (Future<AgendamentoResultado> futuro : futuros) {
			futuro.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS);
		}

		assertThat(contar("agendamento")).isEqualTo(4);
	}

	@Test
	void atualizacaoDeServicoEsperaOLockEEnxergaAgendamentoConfirmadoPelaOutraTransacao() throws Exception {
		TransactionTemplate transacao = new TransactionTemplate(transactionManager);
		Future<?> atualizacao = transacao.execute(status -> {
			service.criar(comando(clienteAna, em(30, 10, 0), hora));
			Future<?> futuro = comoUsuaria(ana, () -> servicoService.atualizar(hora.getId(),
					new ServicoRequest("Hora", null, new BigDecimal("130.00"), 60)));
			try {
				assertThat(aguardarTransacaoBloqueadaNaLinhaDeUsuario()).isTrue();
				assertThat(futuro.isDone()).isFalse();
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(e);
			}
			return futuro;
		});

		atualizacao.get(ESPERA_SEGUNDOS, TimeUnit.SECONDS);

		Long id = jdbc.queryForObject("SELECT id FROM agendamento", Long.class);
		assertThat((BigDecimal) item(id, hora.getId()).get("preco_aplicado")).isEqualByComparingTo("130.00");
	}
}
