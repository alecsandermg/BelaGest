package com.belagest.BelaGest.servico;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.servico.dto.ServicoAtivacaoRequest;
import com.belagest.BelaGest.servico.dto.ServicoRequest;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class ServicoDtoValidationTest {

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

	private static ServicoRequest request(String nome, String preco, Integer duracao) {
		return new ServicoRequest(nome, null, preco == null ? null : new BigDecimal(preco), duracao);
	}

	@Test
	void aceitaDadosValidos() {
		assertThat(validator.validate(request("Massagem", "99.90", 30))).isEmpty();
		assertThat(validator.validate(request("a".repeat(120), "99999999.99", 1))).isEmpty();
	}

	@Test
	void rejeitaNomeEmBrancoOuLongo() {
		assertThat(campos(validator.validate(request("  ", "10.00", 30)))).containsExactly("nome");
		assertThat(campos(validator.validate(request("a".repeat(121), "10.00", 30)))).containsExactly("nome");
	}

	@Test
	void rejeitaPrecoNuloZeroNegativoOuComPrecisaoExcedida() {
		for (String preco : new String[] { null, "0", "0.00", "-1.00", "10.123", "100000000.00" }) {
			assertThat(campos(validator.validate(request("Massagem", preco, 30))))
					.as("preco %s", preco).containsExactly("preco");
		}
	}

	@Test
	void rejeitaDuracaoNulaZeroOuNegativa() {
		for (Integer duracao : new Integer[] { null, 0, -10 }) {
			assertThat(campos(validator.validate(request("Massagem", "10.00", duracao))))
					.as("duracao %s", duracao).containsExactly("duracaoMinutos");
		}
	}

	@Test
	void ativacaoExigeCampoAtivo() {
		assertThat(validator.validate(new ServicoAtivacaoRequest(true))).isEmpty();
		assertThat(campos(validator.validate(new ServicoAtivacaoRequest(null)))).containsExactly("ativo");
	}
}
