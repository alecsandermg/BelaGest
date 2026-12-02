package com.belagest.BelaGest.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MaxUtf8BytesValidatorTest {

	private static class Holder {

		@MaxUtf8Bytes(72)
		String valor;
	}

	private MaxUtf8BytesValidator validator;

	@BeforeEach
	void setUp() throws NoSuchFieldException {
		validator = new MaxUtf8BytesValidator();
		validator.initialize(Holder.class.getDeclaredField("valor").getAnnotation(MaxUtf8Bytes.class));
	}

	private boolean valido(String valor) {
		return validator.isValid(valor, null);
	}

	@Test
	void aceitaValorNulo() {
		assertThat(valido(null)).isTrue();
	}

	@Test
	void aceita72CaracteresAscii() {
		assertThat(valido("a".repeat(72))).isTrue();
	}

	@Test
	void rejeita73CaracteresAscii() {
		assertThat(valido("a".repeat(73))).isFalse();
	}

	@Test
	void rejeita40CaracteresCedilhaCom80Bytes() {
		String valor = "ç".repeat(40);

		assertThat(valor.getBytes(StandardCharsets.UTF_8)).hasSize(80);
		assertThat(valido(valor)).isFalse();
	}

	@Test
	void aceita36CaracteresCedilhaCom72Bytes() {
		String valor = "ç".repeat(36);

		assertThat(valor.getBytes(StandardCharsets.UTF_8)).hasSize(72);
		assertThat(valido(valor)).isTrue();
	}

	@Test
	void validaEmojisPorBytesEmUtf8() {
		String limite = "😀".repeat(18);
		String excedido = "😀".repeat(19);

		assertThat(limite.getBytes(StandardCharsets.UTF_8)).hasSize(72);
		assertThat(excedido.getBytes(StandardCharsets.UTF_8)).hasSize(76);
		assertThat(valido(limite)).isTrue();
		assertThat(valido(excedido)).isFalse();
	}

	@Test
	void validaCaracteresMultibyteMisturados() {
		// 3 (€) + 4 (emoji) + 2 (ç) + 63 ASCII = 72 bytes
		String limite = "€😀ç" + "a".repeat(63);

		assertThat(limite.getBytes(StandardCharsets.UTF_8)).hasSize(72);
		assertThat(valido(limite)).isTrue();
		assertThat(valido(limite + "a")).isFalse();
	}

}
