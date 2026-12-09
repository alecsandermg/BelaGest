package com.belagest.BelaGest.anamnese;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.anamnese.dto.AnamneseCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseDetalheDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemCriacaoDTO;
import com.belagest.BelaGest.anamnese.dto.AnamneseItemDTO;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class AnamneseDtoValidationTest {

	private static ValidatorFactory fabrica;
	private static Validator validator;

	@BeforeAll
	static void iniciar() {
		fabrica = Validation.buildDefaultValidatorFactory();
		validator = fabrica.getValidator();
	}

	@AfterAll
	static void encerrar() {
		fabrica.close();
	}

	private static Set<String> campos(Set<? extends ConstraintViolation<?>> violacoes) {
		return violacoes.stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
	}

	private static AnamneseItemCriacaoDTO item() {
		return new AnamneseItemCriacaoDTO("ALERGIA", "Possui alergia?", "Sim", null);
	}

	@Test
	void fichaValidaComDetalhesOpcionais() {
		assertThat(validator.validate(new AnamneseCriacaoDTO(true, "2026-01", List.of(item())))).isEmpty();
	}

	@Test
	void rejeitaDeclaracaoNaoConfirmadaOuAusente() {
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(false, "2026-01", List.of(item())))))
				.containsExactly("declaracaoVeracidade");
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(null, "2026-01", List.of(item())))))
				.containsExactly("declaracaoVeracidade");
	}

	@Test
	void rejeitaVersaoDoAvisoDePrivacidadeAusenteOuAcimaDoLimite() {
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(true, " ", List.of(item())))))
				.containsExactly("versaoAvisoPrivacidade");
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(true, "v".repeat(31), List.of(item())))))
				.containsExactly("versaoAvisoPrivacidade");
		assertThat(validator.validate(new AnamneseCriacaoDTO(true, "v".repeat(30), List.of(item())))).isEmpty();
	}

	@Test
	void rejeitaListaDeRespostasVaziaOuNula() {
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(true, "2026-01", List.of()))))
				.containsExactly("respostas");
		assertThat(campos(validator.validate(new AnamneseCriacaoDTO(true, "2026-01", null))))
				.containsExactly("respostas");
	}

	@Test
	void validaCadaItemDaLista() {
		AnamneseItemCriacaoDTO invalido = new AnamneseItemCriacaoDTO(
				"A".repeat(61), "P".repeat(256), " ", null);

		assertThat(validator.validate(new AnamneseCriacaoDTO(true, "2026-01", List.of(invalido))))
				.extracting(v -> v.getPropertyPath().toString().replaceAll("\\[\\d+\\]", "[]"))
				.containsExactlyInAnyOrder(
						"respostas[].codigoPergunta", "respostas[].pergunta", "respostas[].resposta");
	}

	@Test
	void dtoDeEntradaNaoAceitaIdsNemVersaoNemDatas() {
		for (Class<?> dto : new Class<?>[] { AnamneseCriacaoDTO.class, AnamneseItemCriacaoDTO.class }) {
			assertThat(Arrays.stream(dto.getRecordComponents()).map(c -> c.getName()))
					.doesNotContain("id", "usuarioId", "clienteId", "versao",
							"dataEnvio", "dataConfirmacao", "dataCriacao");
		}
	}

	@Test
	void toStringNaoExpoeRespostasDeSaude() {
		AnamneseItemCriacaoDTO sensivel = new AnamneseItemCriacaoDTO(
				"DOENCA", "Doença?", "Diabetes tipo 2", "Usa insulina");
		AnamneseCriacaoDTO entrada = new AnamneseCriacaoDTO(true, "2026-01", List.of(sensivel));
		AnamneseDetalheDTO saida = new AnamneseDetalheDTO(1L, 2L, 1, null, null, true, null, "2026-01",
				List.of(new AnamneseItemDTO(
						"DOENCA", "Doença?", "Diabetes tipo 2", "Usa insulina")));

		for (String texto : new String[] { entrada.toString(), sensivel.toString(), saida.toString(),
				saida.respostas().get(0).toString() }) {
			assertThat(texto).doesNotContain("Diabetes", "insulina");
		}
	}

}
