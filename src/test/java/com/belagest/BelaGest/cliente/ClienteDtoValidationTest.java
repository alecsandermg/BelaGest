package com.belagest.BelaGest.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.cliente.dto.ClienteAtualizacaoDTO;
import com.belagest.BelaGest.cliente.dto.ClienteCadastroDTO;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class ClienteDtoValidationTest {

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
		return violacoes.stream()
				.map(v -> v.getPropertyPath().toString())
				.collect(Collectors.toSet());
	}

	@Test
	void cadastroComApenasCamposObrigatoriosEValido() {
		assertThat(validator.validate(
				new ClienteCadastroDTO("Carla", "11988887777", null, null, null))).isEmpty();
	}

	@Test
	void cadastroComTodosOsCamposValidosEValido() {
		assertThat(validator.validate(new ClienteCadastroDTO(
				"Carla", "11988887777", "carla@exemplo.com",
				LocalDate.of(1990, 5, 20), "Observação longa".repeat(1000)))).isEmpty();
	}

	@Test
	void cadastroRejeitaNomeETelefoneVaziosOuNulos() {
		assertThat(campos(validator.validate(new ClienteCadastroDTO(null, "  ", null, null, null))))
				.containsExactlyInAnyOrder("nome", "telefone");
		assertThat(campos(validator.validate(new ClienteCadastroDTO("", null, null, null, null))))
				.containsExactlyInAnyOrder("nome", "telefone");
	}

	@Test
	void cadastroRejeitaCamposAcimaDoLimiteDaColuna() {
		assertThat(campos(validator.validate(new ClienteCadastroDTO(
				"a".repeat(121), "1".repeat(21), "a".repeat(143) + "@b.com", null, null))))
				.containsExactlyInAnyOrder("nome", "telefone", "email");
		assertThat(validator.validate(new ClienteCadastroDTO(
				"a".repeat(120), "1".repeat(20), null, null, null))).isEmpty();
	}

	@Test
	void cadastroRejeitaEmailInvalidoEDataDeNascimentoFutura() {
		assertThat(campos(validator.validate(new ClienteCadastroDTO(
				"Carla", "11988887777", "invalido", LocalDate.now().plusDays(1), null))))
				.containsExactlyInAnyOrder("email", "dataNascimento");
	}

	@Test
	void atualizacaoAplicaAsMesmasRegras() {
		assertThat(validator.validate(
				new ClienteAtualizacaoDTO("Carla", "11988887777", null, null, null))).isEmpty();
		assertThat(campos(validator.validate(new ClienteAtualizacaoDTO(
				" ", "", "invalido", LocalDate.now().plusDays(1), null))))
				.containsExactlyInAnyOrder("nome", "telefone", "email", "dataNascimento");
	}

	@Test
	void dtosDeEntradaNaoPossuemIdNemUsuarioId() {
		for (Class<?> dto : new Class<?>[] { ClienteCadastroDTO.class, ClienteAtualizacaoDTO.class }) {
			assertThat(Arrays.stream(dto.getRecordComponents()).map(c -> c.getName()))
					.doesNotContain("id", "usuarioId", "usuario");
		}
	}

}
