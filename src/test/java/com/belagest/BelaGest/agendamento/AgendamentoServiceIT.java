package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoInativoException;
import com.belagest.BelaGest.servico.ServicoNaoEncontradoException;

class AgendamentoServiceIT extends AgendamentoITBase {

	// ---------- Criação ----------

	@Test
	void criaAgendamentoComUmServicoEHistoricoInicial() {
		Servico limpeza = criarServico(ana, "Limpeza de pele", "150.00", 60);

		AgendamentoResultado r = service.criar(comando(clienteAna, em(30, 10, 0), limpeza));

		assertThat(r.id()).isPositive();
		assertThat(r.clienteId()).isEqualTo(clienteAna.getId());
		assertThat(r.status()).isEqualTo(AgendamentoStatus.AGENDADO);
		assertThat(r.dataHoraInicio()).isEqualTo(em(30, 10, 0));
		assertThat(r.dataHoraFim()).isEqualTo(em(30, 11, 0));
		assertThat(r.duracaoTotalMinutos()).isEqualTo(60);
		assertThat(r.precoTotal()).isEqualByComparingTo("150.00");
		assertThat(r.foraDoHorarioComercial()).isFalse();
		assertThat(r.servicos()).hasSize(1);
		assertThat(statusNoBanco(r.id())).isEqualTo("AGENDADO");
		assertThat(jdbc.queryForObject("SELECT usuario_id FROM agendamento WHERE id = ?", Long.class, r.id()))
				.isEqualTo(ana.getId());

		List<Map<String, Object>> historico = historico(r.id());
		assertThat(historico).hasSize(1);
		assertThat(historico.get(0).get("status_anterior")).isNull();
		assertThat(historico.get(0).get("status_novo")).isEqualTo("AGENDADO");
		assertThat(historico.get(0).get("alterado_por_usuario_id")).isEqualTo(ana.getId());
		assertThat(historico.get(0).get("data_alteracao")).isNotNull();
	}

	@Test
	void criaComVariosServicosSomandoDuracaoEPrecoEPersistindoValoresAplicados() {
		Servico limpeza = criarServico(ana, "Limpeza", "150.00", 60);
		Servico massagem = criarServico(ana, "Massagem", "80.50", 45);
		Servico unha = criarServico(ana, "Unha", "40.25", 30);

		AgendamentoResultado r = service.criar(new AgendamentoComando(clienteAna.getId(), em(30, 14, 0),
				List.of(limpeza.getId(), massagem.getId(), unha.getId()), "  Primeira visita  "));

		assertThat(r.duracaoTotalMinutos()).isEqualTo(135);
		assertThat(r.precoTotal()).isEqualByComparingTo("270.75");
		assertThat(r.dataHoraFim()).isEqualTo(em(30, 16, 15));
		assertThat(r.observacoes()).isEqualTo("Primeira visita");
		assertThat(r.servicos()).extracting(AgendamentoResultado.ItemServico::servicoId)
				.containsExactly(limpeza.getId(), massagem.getId(), unha.getId());
		assertThat(item(r.id(), massagem.getId()).get("preco_aplicado")).isEqualTo(new java.math.BigDecimal("80.50"));
		assertThat(item(r.id(), massagem.getId()).get("duracao_aplicada")).isEqualTo(45);
		assertThat(contar("agendamento_servico")).isEqualTo(3);
	}

	@Test
	void rejeitaClienteEServicoDeOutraUsuariaOuInativoSemGravarNada() {
		Servico meu = criarServico(ana, "Meu", "10.00", 30);
		Servico alheio = criarServico(bia, "Alheio", "10.00", 30);
		Servico inativo = criarServico(ana, "Inativo", "10.00", 30, false);
		Instant inicio = em(30, 10, 0);

		assertThatThrownBy(() -> service.criar(comando(clienteBia, inicio, meu)))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, inicio, alheio)))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, inicio, meu, alheio)))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, inicio, inativo)))
				.isInstanceOf(ServicoInativoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, inicio, meu, inativo)))
				.isInstanceOf(ServicoInativoException.class);

		assertThat(contar("agendamento")).isZero();
		assertThat(contar("agendamento_servico")).isZero();
		assertThat(contar("agendamento_status_historico")).isZero();
	}

	@Test
	void rejeitaListaDeServicosVaziaNulaEDuplicada() {
		Servico meu = criarServico(ana, "Meu", "10.00", 30);
		Instant inicio = em(30, 10, 0);

		assertThatThrownBy(() -> service.criar(new AgendamentoComando(clienteAna.getId(), inicio, List.of(), null)))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> service.criar(new AgendamentoComando(clienteAna.getId(), inicio, null, null)))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> service.criar(
				new AgendamentoComando(clienteAna.getId(), inicio, java.util.Arrays.asList(meu.getId(), null), null)))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> service.criar(
				new AgendamentoComando(clienteAna.getId(), inicio, List.of(meu.getId(), meu.getId()), null)))
				.isInstanceOf(AgendamentoInvalidoException.class);
		assertThatThrownBy(() -> service.criar(new AgendamentoComando(null, inicio, List.of(meu.getId()), null)))
				.isInstanceOf(AgendamentoInvalidoException.class);

		assertThat(contar("agendamento")).isZero();
	}

	@Test
	void rejeitaDataHoraAusenteOuPassada() {
		Servico meu = criarServico(ana, "Meu", "10.00", 30);

		assertThatThrownBy(() -> service.criar(comando(clienteAna, null, meu)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, Instant.now().minusSeconds(60), meu)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(-1, 10, 0), meu)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);

		assertThat(contar("agendamento")).isZero();
	}

	@Test
	void aceitaAgendamentoComMaisDeDezAnosNoFuturo() {
		Servico meu = criarServico(ana, "Meu", "10.00", 30);
		Instant inicio = em(365 * 15, 10, 0);

		AgendamentoResultado r = service.criar(comando(clienteAna, inicio, meu));

		assertThat(r.dataHoraInicio()).isEqualTo(inicio);
		assertThat(r.status()).isEqualTo(AgendamentoStatus.AGENDADO);
		assertThat(service.buscar(r.id()).dataHoraInicio()).isEqualTo(inicio);
	}

	@Test
	void permiteAgendarNoDiaAtualQuandoOHorarioAindaEstaNoFuturo() {
		Servico meu = criarServico(ana, "Meu", "10.00", 30);

		AgendamentoResultado r = service.criar(comando(clienteAna, Instant.now().plusSeconds(600), meu));

		assertThat(r.status()).isEqualTo(AgendamentoStatus.AGENDADO);
	}

	// ---------- Disponibilidade ----------

	@Test
	void rejeitaSobreposicaoEmQualquerFormaDeInterseccao() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Servico meiaHora = criarServico(ana, "Meia hora", "10.00", 30);
		service.criar(comando(clienteAna, em(30, 10, 0), hora)); // 10:00–11:00

		for (Instant inicio : List.of(em(30, 10, 0), em(30, 10, 30), em(30, 9, 45), em(30, 10, 15))) {
			assertThatThrownBy(() -> service.criar(comando(clienteAna, inicio, hora)))
					.isInstanceOf(AgendamentoSobrepostoException.class);
		}
		// contido no existente e contendo o existente
		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(30, 10, 15), meiaHora)))
				.isInstanceOf(AgendamentoSobrepostoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(30, 9, 30), hora, meiaHora)))
				.isInstanceOf(AgendamentoSobrepostoException.class);

		assertThat(contar("agendamento")).isEqualTo(1);
	}

	@Test
	void permiteAgendamentosAdjacentes() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		service.criar(comando(clienteAna, em(30, 10, 0), hora)); // 10:00–11:00

		service.criar(comando(clienteAna, em(30, 9, 0), hora)); // termina às 10:00
		service.criar(comando(clienteAna, em(30, 11, 0), hora)); // começa às 11:00

		assertThat(contar("agendamento")).isEqualTo(3);
	}

	@Test
	void agendamentosCanceladosEConcluidosNaoBloqueiamEConfirmadosBloqueiam() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Long cancelado = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();
		service.cancelar(cancelado, null, java.util.UUID.randomUUID());
		Long concluido = service.criar(comando(clienteAna, em(31, 10, 0), hora)).id();
		service.confirmar(concluido);
		service.concluir(concluido);

		service.criar(comando(clienteAna, em(30, 10, 0), hora));
		service.criar(comando(clienteAna, em(31, 10, 30), hora));

		Long confirmado = service.criar(comando(clienteAna, em(32, 10, 0), hora)).id();
		service.confirmar(confirmado);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(32, 10, 30), hora)))
				.isInstanceOf(AgendamentoSobrepostoException.class);
		assertThat(contar("agendamento")).isEqualTo(5);
	}

	@Test
	void usuariasDiferentesPodemOcuparOMesmoHorario() {
		Servico daAna = criarServico(ana, "Hora", "10.00", 60);
		Servico daBia = criarServico(bia, "Hora", "10.00", 60);
		service.criar(comando(clienteAna, em(30, 10, 0), daAna));

		autenticarComo(bia);
		AgendamentoResultado r = service.criar(comando(clienteBia, em(30, 10, 0), daBia));

		assertThat(r.status()).isEqualTo(AgendamentoStatus.AGENDADO);
	}

	@Test
	void foraDoHorarioComercialEhApenasAvisoENuncaRestricao() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);

		assertThat(service.criar(comando(clienteAna, em(30, 6, 0), hora)).foraDoHorarioComercial()).isTrue();
		assertThat(service.criar(comando(clienteAna, em(31, 21, 30), hora)).foraDoHorarioComercial()).isTrue();
		assertThat(service.criar(comando(clienteAna, em(32, 22, 0), hora)).foraDoHorarioComercial()).isTrue();
		assertThat(service.criar(comando(clienteAna, em(33, 23, 30), hora)).foraDoHorarioComercial()).isTrue();
		assertThat(service.criar(comando(clienteAna, em(34, 8, 0), hora)).foraDoHorarioComercial()).isFalse();
		assertThat(service.criar(comando(clienteAna, em(35, 21, 0), hora)).foraDoHorarioComercial()).isFalse();
		assertThat(service.criar(comando(clienteAna, em(36, 12, 0), hora)).foraDoHorarioComercial()).isFalse();

		Long id = service.criar(comando(clienteAna, em(37, 6, 0), hora)).id();
		assertThat(service.buscar(id).foraDoHorarioComercial()).isTrue();
		assertThat(contar("agendamento")).isEqualTo(8);
	}

	// ---------- Edição ----------

	@Test
	void editaClienteHorarioEServicosRecalculandoTotaisEPreservandoStatus() {
		Servico limpeza = criarServico(ana, "Limpeza", "150.00", 60);
		Servico massagem = criarServico(ana, "Massagem", "80.00", 30);
		Servico unha = criarServico(ana, "Unha", "40.00", 45);
		var outraCliente = criarCliente(ana, "Débora");
		Long id = service.criar(comando(clienteAna, em(30, 10, 0), limpeza, massagem)).id();
		service.confirmar(id);

		AgendamentoResultado r = service.atualizar(id, new AgendamentoComando(outraCliente.getId(), em(31, 15, 0),
				List.of(massagem.getId(), unha.getId()), "Nova observação"));

		assertThat(r.status()).isEqualTo(AgendamentoStatus.CONFIRMADO);
		assertThat(r.clienteId()).isEqualTo(outraCliente.getId());
		assertThat(r.dataHoraInicio()).isEqualTo(em(31, 15, 0));
		assertThat(r.dataHoraFim()).isEqualTo(em(31, 16, 15));
		assertThat(r.duracaoTotalMinutos()).isEqualTo(75);
		assertThat(r.precoTotal()).isEqualByComparingTo("120.00");
		assertThat(r.observacoes()).isEqualTo("Nova observação");
		assertThat(statusNoBanco(id)).isEqualTo("CONFIRMADO");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento_servico WHERE agendamento_id = ?",
				Integer.class, id)).isEqualTo(2);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM agendamento_servico WHERE agendamento_id = ? AND servico_id = ?
				""", Integer.class, id, limpeza.getId())).isZero();
		assertThat(historico(id)).hasSize(2);
		assertThat(service.buscar(id).servicos()).hasSize(2);
	}

	@Test
	void edicaoPodeMoverODentroDoProprioHorarioSemConflitarConsigoMesmo() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Long id = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();

		AgendamentoResultado r = service.atualizar(id, comando(clienteAna, em(30, 10, 30), hora));

		assertThat(r.dataHoraInicio()).isEqualTo(em(30, 10, 30));
	}

	@Test
	void edicaoRejeitaSobreposicaoENaoAlteraNada() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Servico extra = criarServico(ana, "Extra", "5.00", 60);
		Long primeiro = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id(); // 10:00–11:00
		Long segundo = service.criar(comando(clienteAna, em(30, 12, 0), hora)).id(); // 12:00–13:00

		assertThatThrownBy(() -> service.atualizar(segundo, comando(clienteAna, em(30, 10, 30), hora)))
				.isInstanceOf(AgendamentoSobrepostoException.class);
		// com o serviço extra o primeiro passaria a terminar às 13:30, invadindo o segundo
		assertThatThrownBy(() -> service.atualizar(primeiro, comando(clienteAna, em(30, 11, 30), hora, extra)))
				.isInstanceOf(AgendamentoSobrepostoException.class);

		AgendamentoResultado intacto = service.buscar(segundo);
		assertThat(intacto.dataHoraInicio()).isEqualTo(em(30, 12, 0));
		assertThat(service.buscar(primeiro).servicos()).hasSize(1);
		assertThat(contar("agendamento_servico")).isEqualTo(2);
	}

	@Test
	void edicaoValidaPosseEStatusDosServicosNovosMasMantemOsExistentes() {
		Servico hora = criarServico(ana, "Hora", "10.00", 30);
		Servico alheio = criarServico(bia, "Alheio", "10.00", 30);
		Servico inativo = criarServico(ana, "Inativo", "10.00", 30, false);
		Long id = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();
		jdbc.update("UPDATE servico SET ativo = false WHERE id = ?", hora.getId());

		assertThatThrownBy(() -> service.atualizar(id, comando(clienteAna, em(30, 10, 0), hora, alheio)))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.atualizar(id, comando(clienteAna, em(30, 10, 0), hora, inativo)))
				.isInstanceOf(ServicoInativoException.class);
		assertThatThrownBy(() -> service.atualizar(id, comando(clienteBia, em(30, 10, 0), hora)))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.atualizar(id, new AgendamentoComando(clienteAna.getId(), em(30, 10, 0),
				List.of(), null))).isInstanceOf(AgendamentoInvalidoException.class);

		// serviço que já fazia parte do agendamento permanece, mesmo inativo
		AgendamentoResultado r = service.atualizar(id,
				new AgendamentoComando(clienteAna.getId(), em(30, 10, 0), List.of(hora.getId()), "ok"));
		assertThat(r.servicos()).hasSize(1);
		assertThat(r.observacoes()).isEqualTo("ok");
	}

	@Test
	void naoPermiteEditarConcluidosECancelados() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Long concluido = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();
		service.confirmar(concluido);
		service.concluir(concluido);
		Long cancelado = service.criar(comando(clienteAna, em(31, 10, 0), hora)).id();
		service.cancelar(cancelado, "Desistiu", java.util.UUID.randomUUID());

		assertThatThrownBy(() -> service.atualizar(concluido, comando(clienteAna, em(33, 10, 0), hora)))
				.isInstanceOf(AgendamentoNaoEditavelException.class);
		assertThatThrownBy(() -> service.atualizar(cancelado, comando(clienteAna, em(33, 10, 0), hora)))
				.isInstanceOf(AgendamentoNaoEditavelException.class);

		assertThat(service.buscar(concluido).dataHoraInicio()).isEqualTo(em(30, 10, 0));
		assertThat(service.buscar(cancelado).dataHoraInicio()).isEqualTo(em(31, 10, 0));
	}

	@Test
	void edicaoSoExigeFuturoQuandoOHorarioMuda() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Instant passado = Instant.now().minusSeconds(7200);
		Long id = jdbc.queryForObject("""
				INSERT INTO agendamento (usuario_id, cliente_id, data_hora_inicio) VALUES (?, ?, ?) RETURNING id
				""", Long.class, ana.getId(), clienteAna.getId(), java.sql.Timestamp.from(passado));
		jdbc.update("""
				INSERT INTO agendamento_servico (agendamento_id, servico_id, preco_aplicado, duracao_aplicada)
				VALUES (?, ?, 10, 60)
				""", id, hora.getId());

		AgendamentoResultado r = service.atualizar(id, new AgendamentoComando(clienteAna.getId(),
				service.buscar(id).dataHoraInicio(), List.of(hora.getId()), "Só observação"));
		assertThat(r.observacoes()).isEqualTo("Só observação");

		assertThatThrownBy(() -> service.atualizar(id, comando(clienteAna, passado.minusSeconds(3600), hora)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);
	}

	// ---------- Status ----------

	private static final Map<AgendamentoStatus, Set<AgendamentoStatus>> PERMITIDAS = Map.of(
			AgendamentoStatus.AGENDADO, Set.of(AgendamentoStatus.CONFIRMADO, AgendamentoStatus.CANCELADO),
			AgendamentoStatus.CONFIRMADO, Set.of(AgendamentoStatus.CONCLUIDO, AgendamentoStatus.CANCELADO),
			AgendamentoStatus.CONCLUIDO, Set.of(),
			AgendamentoStatus.CANCELADO, Set.of());

	private Long emEstado(AgendamentoStatus alvo, int dia, Servico servico) {
		Long id = service.criar(comando(clienteAna, em(dia, 10, 0), servico)).id();
		switch (alvo) {
			case CONFIRMADO -> service.confirmar(id);
			case CONCLUIDO -> {
				service.confirmar(id);
				service.concluir(id);
			}
			case CANCELADO -> service.cancelar(id, null, java.util.UUID.randomUUID());
			default -> {
			}
		}
		return id;
	}

	private AgendamentoResultado executar(AgendamentoStatus destino, Long id) {
		return switch (destino) {
			case CONFIRMADO -> service.confirmar(id);
			case CONCLUIDO -> service.concluir(id);
			case CANCELADO -> service.cancelar(id, null, java.util.UUID.randomUUID());
			default -> throw new IllegalArgumentException();
		};
	}

	@Test
	void realizaTodasAsTransicoesPermitidasRegistrandoHistorico() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		int dia = 30;
		for (var origem : PERMITIDAS.entrySet()) {
			for (AgendamentoStatus destino : origem.getValue()) {
				Long id = emEstado(origem.getKey(), dia++, hora);
				long antes = historico(id).size();

				AgendamentoResultado r = executar(destino, id);

				assertThat(r.status()).isEqualTo(destino);
				assertThat(statusNoBanco(id)).isEqualTo(destino.name());
				List<Map<String, Object>> historico = historico(id);
				assertThat(historico).hasSize((int) antes + 1);
				Map<String, Object> ultimo = historico.get(historico.size() - 1);
				assertThat(ultimo.get("status_anterior")).isEqualTo(origem.getKey().name());
				assertThat(ultimo.get("status_novo")).isEqualTo(destino.name());
				assertThat(ultimo.get("alterado_por_usuario_id")).isEqualTo(ana.getId());
				assertThat(historico.get(0).get("status_anterior")).isNull(); // histórico anterior preservado
			}
		}
	}

	@Test
	void rejeitaTodasAsTransicoesInvalidasSemAlterarStatusNemHistorico() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		int dia = 30;
		for (AgendamentoStatus origem : AgendamentoStatus.values()) {
			for (AgendamentoStatus destino : List.of(AgendamentoStatus.CONFIRMADO, AgendamentoStatus.CONCLUIDO,
					AgendamentoStatus.CANCELADO)) {
				if (PERMITIDAS.get(origem).contains(destino)) {
					continue;
				}
				Long id = emEstado(origem, dia++, hora);
				long historicoAntes = historico(id).size();

				assertThatThrownBy(() -> executar(destino, id))
						.isInstanceOfSatisfying(TransicaoStatusInvalidaException.class, ex -> {
							assertThat(ex.getDe()).isEqualTo(origem);
							assertThat(ex.getPara()).isEqualTo(destino);
						});

				assertThat(statusNoBanco(id)).isEqualTo(origem.name());
				assertThat(historico(id)).hasSize((int) historicoAntes);
			}
		}
	}

	@Test
	void cancelamentoRegistraMotivoOpcionalDataELiberaOHorarioSemExcluirFisicamente() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Long comMotivo = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();
		Long semMotivo = service.criar(comando(clienteAna, em(31, 10, 0), hora)).id();
		Long motivoEmBranco = service.criar(comando(clienteAna, em(32, 10, 0), hora)).id();
		Instant antes = Instant.now().minusSeconds(1);

		AgendamentoResultado r = service.cancelar(comMotivo, "  Cliente desistiu  ", java.util.UUID.randomUUID());
		service.cancelar(semMotivo, null, java.util.UUID.randomUUID());
		service.cancelar(motivoEmBranco, "   ", java.util.UUID.randomUUID());

		Instant depois = Instant.now().plusSeconds(1);
		assertThat(r.status()).isEqualTo(AgendamentoStatus.CANCELADO);
		assertThat(r.dataCancelamento()).isBetween(antes, depois);
		assertThat(historico(comMotivo).get(1).get("motivo")).isEqualTo("Cliente desistiu");
		assertThat(historico(semMotivo).get(1).get("motivo")).isNull();
		assertThat(historico(motivoEmBranco).get(1).get("motivo")).isNull();
		assertThat(jdbc.queryForObject("SELECT data_cancelamento FROM agendamento WHERE id = ?",
				java.sql.Timestamp.class, semMotivo)).isNotNull();

		// horário liberado e registro preservado
		service.criar(comando(clienteAna, em(30, 10, 0), hora));
		assertThat(contar("agendamento")).isEqualTo(4);
		assertThat(statusNoBanco(comMotivo)).isEqualTo("CANCELADO");
		assertThat(Arrays.stream(AgendamentoService.class.getMethods()).map(Method::getName))
				.noneMatch(nome -> nome.startsWith("excluir") || nome.startsWith("delete")
						|| nome.startsWith("remover") || nome.startsWith("remove"));
	}

	@Test
	void naoConfirmaNemConcluiComDataDeCancelamento() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		Long id = service.criar(comando(clienteAna, em(30, 10, 0), hora)).id();
		service.confirmar(id);
		service.concluir(id);

		assertThat(jdbc.queryForObject("SELECT data_cancelamento FROM agendamento WHERE id = ?",
				java.sql.Timestamp.class, id)).isNull();
	}

	// ---------- Consultas ----------

	@Test
	void listaPorPeriodoSemiabertoEPorClienteEmOrdem() {
		Servico hora = criarServico(ana, "Hora", "10.00", 60);
		var outraCliente = criarCliente(ana, "Débora");
		Long dentro1 = service.criar(comando(clienteAna, em(30, 14, 0), hora)).id();
		Long dentro2 = service.criar(comando(outraCliente, em(30, 9, 0), hora)).id();
		service.criar(comando(clienteAna, em(31, 9, 0), hora)); // no limite final (exclusivo)
		service.criar(comando(clienteAna, em(29, 9, 0), hora)); // antes

		List<AgendamentoResultado> periodo = service.listarPorPeriodo(em(30, 0, 0), em(31, 9, 0));
		assertThat(periodo).extracting(AgendamentoResultado::id).containsExactly(dentro2, dentro1);
		assertThat(periodo.get(0).servicos()).hasSize(1);
		assertThat(service.listarPorCliente(clienteAna.getId())).hasSize(3);
		assertThat(service.listarPorCliente(outraCliente.getId())).extracting(AgendamentoResultado::id)
				.containsExactly(dentro2);

		assertThatThrownBy(() -> service.listarPorPeriodo(em(31, 0, 0), em(30, 0, 0)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);
		assertThatThrownBy(() -> service.listarPorPeriodo(null, em(30, 0, 0)))
				.isInstanceOf(DataHoraAgendamentoInvalidaException.class);
	}

	// ---------- Isolamento entre usuárias ----------

	@Test
	void isolamentoCompletoEntreUsuarias() {
		Servico daAna = criarServico(ana, "Hora", "10.00", 60);
		Servico daBia = criarServico(bia, "Hora", "10.00", 60);
		Long idAna = service.criar(comando(clienteAna, em(30, 10, 0), daAna)).id();

		autenticarComo(bia);
		Long idBia = service.criar(comando(clienteBia, em(30, 10, 0), daBia)).id();

		assertThatThrownBy(() -> service.buscar(idAna)).isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.atualizar(idAna, comando(clienteBia, em(31, 10, 0), daBia)))
				.isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.confirmar(idAna)).isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.concluir(idAna)).isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.cancelar(idAna, "x", java.util.UUID.randomUUID())).isInstanceOf(AgendamentoNaoEncontradoException.class);
		assertThatThrownBy(() -> service.listarPorCliente(clienteAna.getId()))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteAna, em(31, 10, 0), daBia)))
				.isInstanceOf(ClienteNaoEncontradoException.class);
		assertThatThrownBy(() -> service.criar(comando(clienteBia, em(31, 10, 0), daAna)))
				.isInstanceOf(ServicoNaoEncontradoException.class);
		assertThat(service.listarPorPeriodo(em(0, 0, 0), em(60, 0, 0))).extracting(AgendamentoResultado::id)
				.containsExactly(idBia);

		// foreign e inexistente são indistinguíveis
		assertThatThrownBy(() -> service.buscar(idAna)).hasMessage(
				catchThrowable(() -> service.buscar(999_999L)).getMessage());

		// nada foi alterado na agenda da Ana
		assertThat(statusNoBanco(idAna)).isEqualTo("AGENDADO");
		assertThat(historico(idAna)).hasSize(1);
		autenticarComo(ana);
		assertThat(service.buscar(idAna).dataHoraInicio()).isEqualTo(em(30, 10, 0));
		assertThat(service.listarPorPeriodo(em(0, 0, 0), em(60, 0, 0))).extracting(AgendamentoResultado::id)
				.containsExactly(idAna);
	}

	private static Throwable catchThrowable(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
		return org.assertj.core.api.Assertions.catchThrowable(callable);
	}
}
