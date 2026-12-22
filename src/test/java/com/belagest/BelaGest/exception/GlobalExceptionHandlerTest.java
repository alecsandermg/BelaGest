package com.belagest.BelaGest.exception;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import java.util.List;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.belagest.BelaGest.agendamento.AgendamentoInvalidoException;
import com.belagest.BelaGest.agendamento.AgendamentoNaoEditavelException;
import com.belagest.BelaGest.agendamento.AgendamentoNaoEncontradoException;
import com.belagest.BelaGest.agendamento.AgendamentoSobrepostoException;
import com.belagest.BelaGest.agendamento.AgendamentoStatus;
import com.belagest.BelaGest.agendamento.DataHoraAgendamentoInvalidaException;
import com.belagest.BelaGest.agendamento.TransicaoStatusInvalidaException;
import com.belagest.BelaGest.anamnese.AnamneseInvalidaException;
import com.belagest.BelaGest.anamnese.AnamneseNaoEncontradaException;
import com.belagest.BelaGest.cliente.ClienteComAnamneseException;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.servico.ServicoAlteracaoConflitanteException;
import com.belagest.BelaGest.servico.ServicoPrecoAbaixoDoRecebidoException;
import com.belagest.BelaGest.servico.ServicoInativoException;
import com.belagest.BelaGest.servico.ServicoNaoEncontradoException;
import com.belagest.BelaGest.usuario.EmailJaCadastradoException;
import com.belagest.BelaGest.usuario.dto.UsuarioCadastroDTO;

import jakarta.validation.Valid;

class GlobalExceptionHandlerTest {

	private static final String HASH_SENSIVEL = "$2a$10$hashSensivelDoUsuarioNaoPodeVazar";

	@RestController
	@RequestMapping("/teste")
	static class ControllerFake {

		@PostMapping("/validacao")
		void validar(@Valid @RequestBody UsuarioCadastroDTO dados) {
		}

		@GetMapping("/email-existente")
		void emailExistente() {
			throw new EmailJaCadastradoException();
		}

		@GetMapping("/cliente-inexistente")
		void clienteInexistente() {
			throw new ClienteNaoEncontradoException();
		}

		@GetMapping("/servico-inexistente")
		void servicoInexistente() {
			throw new ServicoNaoEncontradoException();
		}

		@GetMapping("/cliente-com-anamnese")
		void clienteComAnamnese() {
			throw new ClienteComAnamneseException();
		}

		@GetMapping("/anamnese-inexistente")
		void anamneseInexistente() {
			throw new AnamneseNaoEncontradaException();
		}

		@GetMapping("/anamnese-invalida")
		void anamneseInvalida() {
			throw new AnamneseInvalidaException("É necessário confirmar a declaração de veracidade.");
		}

		@GetMapping("/agendamento-inexistente")
		void agendamentoInexistente() {
			throw new AgendamentoNaoEncontradoException();
		}

		@GetMapping("/agendamento-sobreposto")
		void agendamentoSobreposto() {
			throw new AgendamentoSobrepostoException();
		}

		@GetMapping("/transicao-invalida")
		void transicaoInvalida() {
			throw new TransicaoStatusInvalidaException(AgendamentoStatus.CONCLUIDO, AgendamentoStatus.CANCELADO);
		}

		@GetMapping("/agendamento-nao-editavel")
		void agendamentoNaoEditavel() {
			throw new AgendamentoNaoEditavelException(AgendamentoStatus.CANCELADO);
		}

		@GetMapping("/servico-conflitante")
		void servicoConflitante() {
			throw new ServicoAlteracaoConflitanteException(List.of(4L, 9L));
		}

		@GetMapping("/agendamento-total-abaixo-do-recebido")
		void agendamentoTotalAbaixoDoRecebido() {
			throw new com.belagest.BelaGest.agendamento.AgendamentoTotalAbaixoDoRecebidoException(
					new java.math.BigDecimal("100.00"), new java.math.BigDecimal("120.00"));
		}

		@GetMapping("/servico-preco-abaixo-do-recebido")
		void servicoPrecoAbaixoDoRecebido() {
			throw new ServicoPrecoAbaixoDoRecebidoException(List.of(4L, 9L));
		}

		@GetMapping("/chave-idempotencia-ausente")
		void chaveIdempotenciaAusente() {
			com.belagest.BelaGest.shared.ChaveIdempotencia.exigir(null);
		}

		@GetMapping("/chave-idempotencia-invalida")
		void chaveIdempotenciaInvalida() {
			com.belagest.BelaGest.shared.ChaveIdempotencia.exigir("nao-e-uuid");
		}

		@GetMapping("/chave-idempotencia-reutilizada")
		void chaveIdempotenciaReutilizada() {
			throw new com.belagest.BelaGest.shared.ChaveIdempotenciaReutilizadaException();
		}

		@GetMapping("/estorno-acima-do-limite")
		void estornoAcimaDoLimite() {
			throw new com.belagest.BelaGest.financeiro.LancamentoConflitoException(
					"O estorno excede o valor ainda estornável da receita (R$ 40.00).");
		}

		@GetMapping("/correcao-duplicada")
		void correcaoDuplicada() {
			throw new com.belagest.BelaGest.financeiro.LancamentoConflitoException("O estorno já foi corrigido.");
		}

		@GetMapping("/cancelamento-com-valor-recebido")
		void cancelamentoComValorRecebido() {
			throw new com.belagest.BelaGest.agendamento.AgendamentoComValorRecebidoException(
					new java.math.BigDecimal("10"));
		}

		@GetMapping("/agendamento-invalido")
		void agendamentoInvalido() {
			throw new AgendamentoInvalidoException("Informe ao menos um serviço.");
		}

		@GetMapping("/data-hora-invalida")
		void dataHoraInvalida() {
			throw new DataHoraAgendamentoInvalidaException("A data e a hora de início devem estar no futuro.");
		}

		@GetMapping("/servico-inativo")
		void servicoInativo() {
			throw new ServicoInativoException();
		}

		@GetMapping("/integridade-email-hibernate")
		void integridadeEmailHibernate() {
			SQLException sql = new SQLException("detalhe interno", "23505");
			throw new DataIntegrityViolationException("could not execute statement",
					new ConstraintViolationException("detalhe interno", sql, "uk_usuario_email"));
		}

		@GetMapping("/integridade-email-sql")
		void integridadeEmailSql() {
			SQLException sql = new SQLException(
					"ERROR: duplicate key value violates unique constraint \"usuario_email_key\"",
					"23505");
			throw new DataIntegrityViolationException("could not execute statement", sql);
		}

		@GetMapping("/integridade-outra")
		void integridadeOutra() {
			SQLException sql = new SQLException(
					"ERROR: null value in column \"senha_hash\" Detail: Failing row contains ("
							+ HASH_SENSIVEL + ")",
					"23502");
			throw new DataIntegrityViolationException(
					"could not execute statement [" + HASH_SENSIVEL + "]", sql);
		}

		@GetMapping("/inesperado")
		void inesperado() {
			throw new IllegalStateException("falha interna com senha=" + HASH_SENSIVEL);
		}
	}

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ControllerFake())
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();
	}

	private ResultActions executar(RequestBuilder request) throws Exception {
		return mockMvc.perform(request);
	}

	private void verificarFormato(ResultActions result, int status, String error, String path)
			throws Exception {
		result.andExpect(status().is(status))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.timestamp", notNullValue()))
				.andExpect(jsonPath("$.status").value(status))
				.andExpect(jsonPath("$.error").value(error))
				.andExpect(jsonPath("$.message", notNullValue()))
				.andExpect(jsonPath("$.path").value(path));
	}

	private void verificarSemInformacoesSensiveis(ResultActions result) throws Exception {
		result.andExpect(content().string(not(containsString(HASH_SENSIVEL))))
				.andExpect(content().string(not(containsString("$2a$"))))
				.andExpect(content().string(not(containsString("senha_hash"))))
				.andExpect(content().string(not(containsString("Exception"))))
				.andExpect(content().string(not(containsString("org.springframework"))))
				.andExpect(content().string(not(containsString("org.hibernate"))))
				.andExpect(content().string(not(containsString("java.sql"))))
				.andExpect(content().string(not(containsString("stackTrace"))))
				.andExpect(content().string(not(containsString("SQL"))));
	}

	@Test
	void argumentoInvalidoRetorna400ComErrosPorCampo() throws Exception {
		ResultActions result = executar(post("/teste/validacao")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"nome\":\"\",\"email\":\"invalido\",\"senha\":\"1234567\"}"));

		verificarFormato(result, 400, "Bad Request", "/teste/validacao");
		result.andExpect(jsonPath("$.errors", hasSize(3)))
				.andExpect(jsonPath("$.errors[*].field")
						.value(containsInAnyOrder("nome", "email", "senha")))
				.andExpect(jsonPath("$.errors[0].message", notNullValue()))
				// o valor rejeitado não deve ser devolvido
				.andExpect(content().string(not(containsString("1234567"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void jsonMalformadoRetorna400() throws Exception {
		ResultActions result = executar(post("/teste/validacao")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"nome\": \"Maria\", \"senha\": \"segredo-do-usuario\""));

		verificarFormato(result, 400, "Bad Request", "/teste/validacao");
		result.andExpect(jsonPath("$.errors").doesNotExist())
				.andExpect(content().string(not(containsString("segredo-do-usuario"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void emailJaCadastradoRetorna409() throws Exception {
		ResultActions result = executar(get("/teste/email-existente"));

		verificarFormato(result, 409, "Conflict", "/teste/email-existente");
		result.andExpect(jsonPath("$.message").value("Este e-mail já está cadastrado."))
				.andExpect(jsonPath("$.errors").doesNotExist());
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void clienteNaoEncontradoRetorna404() throws Exception {
		ResultActions result = executar(get("/teste/cliente-inexistente"));

		verificarFormato(result, 404, "Not Found", "/teste/cliente-inexistente");
		result.andExpect(jsonPath("$.message").value("Cliente não encontrado."))
				.andExpect(jsonPath("$.errors").doesNotExist());
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void clienteComAnamneseRetorna409ComMensagemGenerica() throws Exception {
		ResultActions result = executar(get("/teste/cliente-com-anamnese"));

		verificarFormato(result, 409, "Conflict", "/teste/cliente-com-anamnese");
		result.andExpect(jsonPath("$.message")
				.value("Não é possível excluir esta cliente porque ela possui registros associados."))
				.andExpect(jsonPath("$.message", not(containsString("anamnese"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void servicoNaoEncontradoRetorna404() throws Exception {
		ResultActions result = executar(get("/teste/servico-inexistente"));

		verificarFormato(result, 404, "Not Found", "/teste/servico-inexistente");
		result.andExpect(jsonPath("$.message").value("Serviço não encontrado."));
	}

	@Test
	void anamneseNaoEncontradaRetorna404() throws Exception {
		ResultActions result = executar(get("/teste/anamnese-inexistente"));

		verificarFormato(result, 404, "Not Found", "/teste/anamnese-inexistente");
		result.andExpect(jsonPath("$.message").value("Anamnese não encontrada."));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void anamneseInvalidaRetorna400ComMensagemDeNegocio() throws Exception {
		ResultActions result = executar(get("/teste/anamnese-invalida"));

		verificarFormato(result, 400, "Bad Request", "/teste/anamnese-invalida");
		result.andExpect(jsonPath("$.message").value("É necessário confirmar a declaração de veracidade."));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void excecoesDeAgendaConflitantesRetornam409ComMensagemDeNegocio() throws Exception {
		verificarFormato(executar(get("/teste/agendamento-sobreposto")), 409, "Conflict",
				"/teste/agendamento-sobreposto");
		executar(get("/teste/agendamento-sobreposto"))
				.andExpect(jsonPath("$.message").value("O horário informado conflita com outro agendamento."));

		verificarFormato(executar(get("/teste/transicao-invalida")), 409, "Conflict", "/teste/transicao-invalida");
		executar(get("/teste/transicao-invalida")).andExpect(
				jsonPath("$.message").value("Não é possível alterar o agendamento de CONCLUIDO para CANCELADO."));

		verificarFormato(executar(get("/teste/agendamento-nao-editavel")), 409, "Conflict",
				"/teste/agendamento-nao-editavel");

		ResultActions conflito = executar(get("/teste/servico-conflitante"));
		verificarFormato(conflito, 409, "Conflict", "/teste/servico-conflitante");
		conflito.andExpect(jsonPath("$.message", containsString("4, 9")));
		verificarSemInformacoesSensiveis(conflito);

		ResultActions totalAbaixo = executar(get("/teste/agendamento-total-abaixo-do-recebido"));
		verificarFormato(totalAbaixo, 409, "Conflict", "/teste/agendamento-total-abaixo-do-recebido");
		totalAbaixo.andExpect(jsonPath("$.message", containsString("100.00")))
				.andExpect(jsonPath("$.message", containsString("120.00")));
		verificarSemInformacoesSensiveis(totalAbaixo);

		ResultActions precoAbaixo = executar(get("/teste/servico-preco-abaixo-do-recebido"));
		verificarFormato(precoAbaixo, 409, "Conflict", "/teste/servico-preco-abaixo-do-recebido");
		precoAbaixo.andExpect(jsonPath("$.message", containsString("4, 9")));
		verificarSemInformacoesSensiveis(precoAbaixo);
	}

	@Test
	void chaveDeIdempotenciaAusenteOuInvalidaRetorna400() throws Exception {
		ResultActions ausente = executar(get("/teste/chave-idempotencia-ausente"));
		verificarFormato(ausente, 400, "Bad Request", "/teste/chave-idempotencia-ausente");
		ausente.andExpect(jsonPath("$.message").value("O cabeçalho Idempotency-Key é obrigatório."));

		ResultActions invalida = executar(get("/teste/chave-idempotencia-invalida"));
		verificarFormato(invalida, 400, "Bad Request", "/teste/chave-idempotencia-invalida");
		invalida.andExpect(jsonPath("$.message").value("O cabeçalho Idempotency-Key deve ser um UUID válido."));
		verificarSemInformacoesSensiveis(invalida);
	}

	@Test
	void conflitosDeEstornoCorrecaoIdempotenciaECancelamentoRetornam409() throws Exception {
		ResultActions reutilizada = executar(get("/teste/chave-idempotencia-reutilizada"));
		verificarFormato(reutilizada, 409, "Conflict", "/teste/chave-idempotencia-reutilizada");
		reutilizada.andExpect(jsonPath("$.message").value("A chave de idempotência já foi usada em outra requisição."));

		ResultActions limite = executar(get("/teste/estorno-acima-do-limite"));
		verificarFormato(limite, 409, "Conflict", "/teste/estorno-acima-do-limite");
		limite.andExpect(jsonPath("$.message", containsString("40.00")));

		ResultActions duplicada = executar(get("/teste/correcao-duplicada"));
		verificarFormato(duplicada, 409, "Conflict", "/teste/correcao-duplicada");
		duplicada.andExpect(jsonPath("$.message").value("O estorno já foi corrigido."));

		ResultActions saldo = executar(get("/teste/cancelamento-com-valor-recebido"));
		verificarFormato(saldo, 409, "Conflict", "/teste/cancelamento-com-valor-recebido");
		saldo.andExpect(jsonPath("$.message", containsString("10.00")));
		verificarSemInformacoesSensiveis(saldo);
	}

	@Test
	void agendamentoNaoEncontradoRetorna404() throws Exception {
		ResultActions result = executar(get("/teste/agendamento-inexistente"));

		verificarFormato(result, 404, "Not Found", "/teste/agendamento-inexistente");
		result.andExpect(jsonPath("$.message").value("Agendamento não encontrado."));
	}

	@Test
	void dadosDeAgendamentoInvalidosRetornam400() throws Exception {
		ResultActions invalido = executar(get("/teste/agendamento-invalido"));
		verificarFormato(invalido, 400, "Bad Request", "/teste/agendamento-invalido");
		invalido.andExpect(jsonPath("$.message").value("Informe ao menos um serviço."));

		verificarFormato(executar(get("/teste/data-hora-invalida")), 400, "Bad Request", "/teste/data-hora-invalida");
		ResultActions inativo = executar(get("/teste/servico-inativo"));
		verificarFormato(inativo, 400, "Bad Request", "/teste/servico-inativo");
		inativo.andExpect(jsonPath("$.message").value("O serviço selecionado está inativo."));
	}

	@Test
	void violacaoDaConstraintDeEmailViaHibernateRetorna409() throws Exception {
		ResultActions result = executar(get("/teste/integridade-email-hibernate"));

		verificarFormato(result, 409, "Conflict", "/teste/integridade-email-hibernate");
		result.andExpect(jsonPath("$.message").value("Este e-mail já está cadastrado."))
				.andExpect(content().string(not(containsString("uk_usuario_email"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void violacaoDaConstraintDeEmailViaSqlStateRetorna409() throws Exception {
		ResultActions result = executar(get("/teste/integridade-email-sql"));

		verificarFormato(result, 409, "Conflict", "/teste/integridade-email-sql");
		result.andExpect(content().string(not(containsString("usuario_email_key"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void outraViolacaoDeIntegridadeRetorna400SemDetalhesDoBanco() throws Exception {
		ResultActions result = executar(get("/teste/integridade-outra"));

		verificarFormato(result, 400, "Bad Request", "/teste/integridade-outra");
		result.andExpect(jsonPath("$.message")
				.value("Os dados informados violam uma restrição de integridade."));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void excecaoInesperadaRetorna500SemDetalhesInternos() throws Exception {
		ResultActions result = executar(get("/teste/inesperado"));

		verificarFormato(result, 500, "Internal Server Error", "/teste/inesperado");
		result.andExpect(jsonPath("$.message").value("Erro interno do servidor."))
				.andExpect(content().string(not(containsString("falha interna"))));
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void recursoInexistenteContinuaRetornando404() throws Exception {
		ResultActions result = executar(get("/teste/nao-existe"));

		verificarFormato(result, 404, "Not Found", "/teste/nao-existe");
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void metodoNaoSuportadoContinuaRetornando405() throws Exception {
		ResultActions result = executar(get("/teste/validacao"));

		verificarFormato(result, 405, "Method Not Allowed", "/teste/validacao");
		verificarSemInformacoesSensiveis(result);
	}

	@Test
	void tipoDeConteudoNaoSuportadoContinuaRetornando415() throws Exception {
		ResultActions result = executar(post("/teste/validacao")
				.contentType(MediaType.TEXT_PLAIN)
				.content("texto"));

		verificarFormato(result, 415, "Unsupported Media Type", "/teste/validacao");
		verificarSemInformacoesSensiveis(result);
	}

}
