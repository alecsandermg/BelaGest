package com.belagest.BelaGest.financeiro;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Regra de dependência entre os módulos: todas as dependências apontam de agendamento (e
 * servico) para o pacote de contratos do financeiro. O financeiro nunca importa classes deles,
 * e os demais módulos só importam {@code financeiro.integracao}.
 */
class DependenciasEntreModulosTest {

	private static final Path FONTES = Path.of("src/main/java/com/belagest/BelaGest");
	private static final String BASE = "import com.belagest.BelaGest.";

	private static List<String> importsDe(String pacote) throws IOException {
		try (Stream<Path> arquivos = Files.walk(FONTES.resolve(pacote))) {
			return arquivos.filter(p -> p.toString().endsWith(".java"))
					.flatMap(p -> {
						try {
							return Files.readAllLines(p).stream()
									.filter(l -> l.startsWith(BASE))
									.map(l -> p.getFileName() + ": " + l.trim());
						}
						catch (IOException e) {
							throw new IllegalStateException(e);
						}
					}).toList();
		}
	}

	@Test
	void financeiroNaoImportaAgendamentoNemServico() throws IOException {
		assertThat(importsDe("financeiro")).noneMatch(i -> i.contains("BelaGest.agendamento."))
				.noneMatch(i -> i.contains("BelaGest.servico."))
				.noneMatch(i -> i.contains("BelaGest.cliente."));
	}

	@Test
	void contratosDoFinanceiroNaoDependemDeOutrosModulos() throws IOException {
		assertThat(importsDe("financeiro/integracao")).isEmpty();
	}

	@Test
	void agendamentoEServicoSoImportamOsContratosDoFinanceiro() throws IOException {
		for (String modulo : List.of("agendamento", "servico")) {
			assertThat(importsDe(modulo)).filteredOn(i -> i.contains("BelaGest.financeiro."))
					.allMatch(i -> i.contains("BelaGest.financeiro.integracao."));
		}
	}

	@Test
	void travaDeUsuariaFicaEmPacoteCompartilhado() {
		assertThat(FONTES.resolve("shared/AgendaBloqueio.java")).exists();
		assertThat(FONTES.resolve("agendamento/AgendaBloqueio.java")).doesNotExist();
	}
}
