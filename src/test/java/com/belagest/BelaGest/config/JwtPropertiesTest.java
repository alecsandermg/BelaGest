package com.belagest.BelaGest.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;

class JwtPropertiesTest {

	private static final String SEGREDO_VALIDO = "segredo-ficticio-de-teste-com-mais-de-32-bytes";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(JwtConfig.class)
			.withPropertyValues("belagest.jwt.issuer=belagest", "belagest.jwt.access-token-ttl=30m");

	private static String mensagens(Throwable falha) {
		StringBuilder sb = new StringBuilder();
		for (Throwable t = falha; t != null; t = t.getCause()) {
			sb.append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');
		}
		return sb.toString();
	}

	@Test
	void iniciaComConfiguracaoValida() {
		runner.withPropertyValues("belagest.jwt.secret=" + SEGREDO_VALIDO).run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).hasSingleBean(JwtEncoder.class).hasSingleBean(JwtDecoder.class);
			assertThat(context.getBean(JwtProperties.class).accessTokenTtl()).isEqualTo(Duration.ofMinutes(30));
		});
	}

	@Test
	void falhaQuandoSegredoAusente() {
		runner.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void falhaQuandoSegredoTemMenosDe32BytesSemExporOValor() {
		String segredoCurto = "segredo-curto-31-bytes-xxxxxxxx";
		assertThat(segredoCurto.length()).isEqualTo(31);

		runner.withPropertyValues("belagest.jwt.secret=" + segredoCurto).run(context -> {
			assertThat(context).hasFailed();
			assertThat(mensagens(context.getStartupFailure()))
					.contains("belagest.jwt.secret")
					.doesNotContain(segredoCurto);
		});
	}

	@Test
	void aceitaSegredoComExatamente32Bytes() {
		runner.withPropertyValues("belagest.jwt.secret=" + "a".repeat(32))
				.run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	void falhaQuandoPlaceholderDeProducaoNaoFoiResolvido() {
		// Sem a variável JWT_SECRET, o valor literal do placeholder chega à aplicação
		runner.withPropertyValues("belagest.jwt.secret=${JWT_SECRET}")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void falhaQuandoExpiracaoNaoEPositiva() {
		runner.withPropertyValues("belagest.jwt.secret=" + SEGREDO_VALIDO, "belagest.jwt.access-token-ttl=0s")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void falhaQuandoIssuerEmBranco() {
		runner.withPropertyValues("belagest.jwt.secret=" + SEGREDO_VALIDO, "belagest.jwt.issuer= ")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void toStringNaoExpoeOSegredo() {
		JwtProperties properties = new JwtProperties(SEGREDO_VALIDO, "belagest", Duration.ofMinutes(30));

		assertThat(properties.toString()).doesNotContain(SEGREDO_VALIDO);
	}

	@Test
	void perfilProdFalhaSemJwtSecretNoAmbiente() {
		assumeThat(System.getenv("JWT_SECRET")).isNull();

		new ApplicationContextRunner()
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withUserConfiguration(JwtConfig.class)
				.withPropertyValues("spring.profiles.active=prod")
				.run(context -> {
					assertThat(context).hasFailed();
					assertThat(mensagens(context.getStartupFailure())).contains("belagest.jwt.secret");
				});
	}

	@Test
	void perfilDevIniciaComSegredoFicticioLocal() {
		assumeThat(System.getenv("JWT_SECRET")).isNull();

		new ApplicationContextRunner()
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withUserConfiguration(JwtConfig.class)
				.withPropertyValues("spring.profiles.active=dev")
				.run(context -> {
					assertThat(context).hasNotFailed();
					assertThat(context.getBean(JwtProperties.class).accessTokenTtl())
							.isEqualTo(Duration.ofMinutes(30));
				});
	}

}
