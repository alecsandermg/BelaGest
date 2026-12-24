package com.belagest.BelaGest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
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
		runner.withInitializer(context -> context.getEnvironment().getPropertySources()
				.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
				.withPropertyValues("belagest.jwt.secret=${JWT_SECRET}")
				.run(context -> {
					assertThat(context).hasFailed();
					assertThat(mensagens(context.getStartupFailure())).contains("belagest.jwt.secret");
				});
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

	/** Carrega os arquivos de um perfil ignorando as variáveis de ambiente desta máquina. */
	private ApplicationContextRunner perfil(String nome, String... propriedades) {
		return new ApplicationContextRunner()
				.withInitializer(context -> context.getEnvironment().getPropertySources()
						.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withUserConfiguration(JwtConfig.class)
				.withPropertyValues("spring.profiles.active=" + nome)
				.withPropertyValues(propriedades);
	}

	@ParameterizedTest
	@ValueSource(strings = { "dev", "prod" })
	void perfilFalhaSemJwtSecret(String nome) {
		perfil(nome).run(context -> {
			assertThat(context).hasFailed();
			assertThat(mensagens(context.getStartupFailure())).contains("belagest.jwt.secret");
		});
	}

	@Test
	void perfilDevIniciaComOsSegredosDoAmbiente() {
		perfil("dev", "JWT_SECRET=" + SEGREDO_VALIDO, "DB_PASSWORD=senha-ficticia").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(JwtProperties.class).secret()).isEqualTo(SEGREDO_VALIDO);
			assertThat(context.getEnvironment().getProperty("spring.datasource.password"))
					.isEqualTo("senha-ficticia");
		});
	}

	@Test
	void perfilDevNaoTemSenhaDeBancoPadrao() {
		perfil("dev", "JWT_SECRET=" + SEGREDO_VALIDO).run(context -> assertThat(context.getEnvironment()
				.getProperty("spring.datasource.password")).isEmpty());
	}

}
