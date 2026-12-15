package com.belagest.BelaGest.agendamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.cliente.Cliente;
import com.belagest.BelaGest.cliente.ClienteRepository;
import com.belagest.BelaGest.servico.Servico;
import com.belagest.BelaGest.servico.ServicoRepository;
import com.belagest.BelaGest.support.PostgresTestConfig;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

import jakarta.persistence.EntityManager;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
@Transactional
class AgendamentoRepositoryIT {

    private static final Instant INICIO = Instant.parse("2026-12-01T13:00:00Z");
    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");

    @Autowired
    private AgendamentoRepository agendamentos;
    @Autowired
    private AgendamentoServicoRepository servicosAgendados;
    @Autowired
    private AgendamentoStatusHistoricoRepository historicos;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private ClienteRepository clientes;
    @Autowired
    private ServicoRepository servicos;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private Usuario ana;
    private Usuario bia;
    private Cliente clienteAna;
    private Cliente clienteBia;
    private Servico servicoAna;
    private Servico servicoBia;

    @BeforeEach
    void prepararDados() {
        ana = criarUsuario();
        bia = criarUsuario();
        clienteAna = criarCliente(ana);
        clienteBia = criarCliente(bia);
        servicoAna = criarServico(ana);
        servicoBia = criarServico(bia);
    }

    @Test
    void persisteAgendamentoComRelacionamentosEnumEInstantes() {
        LocalDateTime antes = LocalDateTime.now(FUSO_NEGOCIO).minusSeconds(1);
        Agendamento agendamento = criarAgendamento(ana, clienteAna, INICIO, AgendamentoStatus.AGENDADO);
        Instant cancelamento = Instant.parse("2026-12-01T12:15:00Z");
        agendamento.setObservacoes("Observação");
        agendamento.setDataCancelamento(cancelamento);
        entityManager.flush();
        Long id = agendamento.getId();
        LocalDateTime criacao = agendamento.getDataCriacao();
        entityManager.clear();

        Agendamento lido = agendamentos.findByIdAndUsuarioId(id, ana.getId()).orElseThrow();
        assertThat(lido.getUsuario().getId()).isEqualTo(ana.getId());
        assertThat(lido.getCliente().getId()).isEqualTo(clienteAna.getId());
        assertThat(lido.getDataHoraInicio()).isEqualTo(INICIO);
        assertThat(lido.getDataCancelamento()).isEqualTo(cancelamento);
        assertThat(lido.getStatus()).isEqualTo(AgendamentoStatus.AGENDADO);
        assertThat(lido.getObservacoes()).isEqualTo("Observação");
        assertThat(lido.getDataCriacao()).isAfter(antes).isBefore(LocalDateTime.now(FUSO_NEGOCIO).plusSeconds(1));
        assertThat(lido.getDataAtualizacao()).isNotNull();
        assertThat(lido.getDataCriacao()).isCloseTo(criacao,
                org.assertj.core.api.Assertions.within(1, ChronoUnit.MILLIS));
        assertThat(jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, id))
                .isEqualTo("AGENDADO");
        assertThat(jdbc.queryForObject("""
                SELECT data_hora_inicio = '2026-12-01 10:00:00-03'::timestamptz
                FROM agendamento WHERE id = ?
                """, Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT abs(extract(epoch from (data_criacao - (current_timestamp AT TIME ZONE 'America/Sao_Paulo')))) < 5
                FROM agendamento WHERE id = ?
                """, Boolean.class, id)).isTrue();

        LocalDateTime atualizacaoAnterior = lido.getDataAtualizacao();
        lido.setStatus(AgendamentoStatus.CONFIRMADO);
        entityManager.flush();
        entityManager.clear();
        Agendamento atualizado = agendamentos.findByIdAndUsuarioId(id, ana.getId()).orElseThrow();
        assertThat(atualizado.getDataCriacao()).isEqualTo(lido.getDataCriacao());
        assertThat(atualizado.getDataAtualizacao()).isAfterOrEqualTo(atualizacaoAnterior);
        assertThat(jdbc.queryForObject("SELECT status FROM agendamento WHERE id = ?", String.class, id))
                .isEqualTo("CONFIRMADO");
    }

    @Test
    void consultaPorDonaClienteIntervaloSemiabertoEStatusBloqueante() {
        Agendamento primeiro = criarAgendamento(ana, clienteAna, INICIO, AgendamentoStatus.AGENDADO);
        Agendamento confirmado = criarAgendamento(ana, clienteAna, INICIO.plusSeconds(60), AgendamentoStatus.CONFIRMADO);
        Agendamento concluido = criarAgendamento(ana, clienteAna, INICIO.plusSeconds(120), AgendamentoStatus.CONCLUIDO);
        Agendamento cancelado = criarAgendamento(ana, clienteAna, INICIO.plusSeconds(180), AgendamentoStatus.CANCELADO);
        criarAgendamento(ana, clienteAna, INICIO.minusSeconds(1), AgendamentoStatus.AGENDADO);
        criarAgendamento(ana, clienteAna, INICIO.plusSeconds(240), AgendamentoStatus.AGENDADO);
        Agendamento deBia = criarAgendamento(bia, clienteBia, INICIO, AgendamentoStatus.AGENDADO);
        entityManager.flush();
        entityManager.clear();

        assertThat(agendamentos.findByIdAndUsuarioId(primeiro.getId(), ana.getId())).isPresent();
        assertThat(agendamentos.findByIdAndUsuarioId(primeiro.getId(), bia.getId())).isEmpty();
        assertThat(agendamentos.findByUsuarioIdAndDataHoraInicioGreaterThanEqualAndDataHoraInicioLessThanOrderByDataHoraInicioAscIdAsc(
                ana.getId(), INICIO, INICIO.plusSeconds(240)))
                .extracting(Agendamento::getId)
                .containsExactly(primeiro.getId(), confirmado.getId(), concluido.getId(), cancelado.getId());
        assertThat(agendamentos.findByUsuarioIdAndDataHoraInicioGreaterThanEqualAndDataHoraInicioLessThanOrderByDataHoraInicioAscIdAsc(
                bia.getId(), INICIO, INICIO.plusSeconds(240)))
                .extracting(Agendamento::getId).containsExactly(deBia.getId());
        assertThat(agendamentos.findBloqueantesByUsuarioIdEIntervalo(ana.getId(), INICIO, INICIO.plusSeconds(240)))
                .extracting(Agendamento::getId).containsExactly(primeiro.getId(), confirmado.getId());
        assertThat(agendamentos.findBloqueantesByUsuarioIdEIntervalo(bia.getId(), INICIO, INICIO.plusSeconds(240)))
                .extracting(Agendamento::getId).containsExactly(deBia.getId());
        assertThat(agendamentos.findByUsuarioIdAndClienteIdOrderByDataHoraInicioAscIdAsc(ana.getId(), clienteAna.getId()))
                .hasSize(6);
        assertThat(agendamentos.findByUsuarioIdAndClienteIdOrderByDataHoraInicioAscIdAsc(bia.getId(), clienteAna.getId()))
                .isEmpty();
    }

    @Test
    void persisteEConsultaServicosComIsolamentoEValoresAplicados() {
        Agendamento primeiro = criarAgendamento(ana, clienteAna, INICIO, AgendamentoStatus.AGENDADO);
        Agendamento concluido = criarAgendamento(ana, clienteAna, INICIO.plusSeconds(60), AgendamentoStatus.CONCLUIDO);
        Agendamento outro = criarAgendamento(bia, clienteBia, INICIO, AgendamentoStatus.CONFIRMADO);
        AgendamentoServico item = criarItem(primeiro, servicoAna, "123.45", 75);
        criarItem(concluido, servicoAna, "100.00", 60);
        criarItem(outro, servicoBia, "20.00", 20);
        Long id = item.getId();
        entityManager.flush();
        entityManager.clear();

        AgendamentoServico lido = servicosAgendados
                .findByAgendamentoIdAndServicoIdAndAgendamentoUsuarioId(primeiro.getId(), servicoAna.getId(), ana.getId())
                .orElseThrow();
        assertThat(lido.getId()).isEqualTo(id);
        assertThat(lido.getAgendamento().getId()).isEqualTo(primeiro.getId());
        assertThat(lido.getServico().getId()).isEqualTo(servicoAna.getId());
        assertThat(lido.getPrecoAplicado()).isEqualByComparingTo("123.45");
        assertThat(lido.getDuracaoAplicada()).isEqualTo(75);
        assertThat(servicosAgendados.findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(primeiro.getId(), ana.getId()))
                .extracting(AgendamentoServico::getId).containsExactly(id);
        assertThat(servicosAgendados.findByAgendamentoIdAndAgendamentoUsuarioIdOrderByIdAsc(primeiro.getId(), bia.getId()))
                .isEmpty();
        assertThat(servicosAgendados.findByAgendamentoIdAndServicoIdAndAgendamentoUsuarioId(
                primeiro.getId(), servicoAna.getId(), bia.getId())).isEmpty();
        assertThat(servicosAgendados.findByServicoIdAndAgendamentoUsuarioIdAndAgendamentoStatusIn(
                servicoAna.getId(), ana.getId(), List.of(AgendamentoStatus.AGENDADO, AgendamentoStatus.CONFIRMADO)))
                .extracting(AgendamentoServico::getId).containsExactly(id);
        assertThat(servicosAgendados.findByServicoIdAndAgendamentoUsuarioIdAndAgendamentoStatusIn(
                servicoAna.getId(), bia.getId(), List.of(AgendamentoStatus.AGENDADO, AgendamentoStatus.CONCLUIDO)))
                .isEmpty();

        lido.setPrecoAplicado(new BigDecimal("125.00"));
        lido.setDuracaoAplicada(80);
        servicosAgendados.save(lido);
        entityManager.flush();
        entityManager.clear();
        AgendamentoServico atualizado = servicosAgendados
                .findByAgendamentoIdAndServicoIdAndAgendamentoUsuarioId(primeiro.getId(), servicoAna.getId(), ana.getId())
                .orElseThrow();
        assertThat(atualizado.getPrecoAplicado()).isEqualByComparingTo("125.00");
        assertThat(atualizado.getDuracaoAplicada()).isEqualTo(80);
    }

    @Test
    void historicoEhOrdenadoImutavelEIsoladoPorDona() {
        Agendamento agendamento = criarAgendamento(ana, clienteAna, INICIO, AgendamentoStatus.AGENDADO);
        Instant primeiroInstante = Instant.parse("2026-10-01T12:00:00Z");
        AgendamentoStatusHistorico posterior = criarHistorico(agendamento, AgendamentoStatus.AGENDADO,
                AgendamentoStatus.CONFIRMADO, "Confirmado", primeiroInstante.plusSeconds(60));
        AgendamentoStatusHistorico inicial = criarHistorico(agendamento, null,
                AgendamentoStatus.AGENDADO, null, primeiroInstante);
        AgendamentoStatusHistorico automatico = criarHistorico(agendamento, AgendamentoStatus.CONFIRMADO,
                AgendamentoStatus.CONCLUIDO, null, null);
        entityManager.flush();
        Long inicialId = inicial.getId();
        Long posteriorId = posterior.getId();
        Long automaticoId = automatico.getId();
        entityManager.clear();

        List<AgendamentoStatusHistorico> lista = historicos
                .findByAgendamentoIdAndAgendamentoUsuarioIdOrderByDataAlteracaoAscIdAsc(agendamento.getId(), ana.getId());
        assertThat(lista).extracting(AgendamentoStatusHistorico::getId).containsExactly(inicialId, posteriorId, automaticoId);
        assertThat(lista.get(0).getStatusAnterior()).isNull();
        assertThat(lista.get(0).getStatusNovo()).isEqualTo(AgendamentoStatus.AGENDADO);
        assertThat(lista.get(0).getDataAlteracao()).isEqualTo(primeiroInstante);
        assertThat(lista.get(0).getAlteradoPorUsuario().getId()).isEqualTo(ana.getId());
        assertThat(lista.get(1).getStatusAnterior()).isEqualTo(AgendamentoStatus.AGENDADO);
        assertThat(lista.get(1).getStatusNovo()).isEqualTo(AgendamentoStatus.CONFIRMADO);
        assertThat(lista.get(2).getDataAlteracao()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT status_novo FROM agendamento_status_historico WHERE id = ?",
                String.class, posteriorId)).isEqualTo("CONFIRMADO");
        assertThat(historicos.findByAgendamentoIdAndAgendamentoUsuarioIdOrderByDataAlteracaoAscIdAsc(
                agendamento.getId(), bia.getId())).isEmpty();
        lista.get(1).setMotivo("Alterado");
        entityManager.flush();
        entityManager.clear();
        assertThat(jdbc.queryForObject("SELECT motivo FROM agendamento_status_historico WHERE id = ?",
                String.class, posteriorId)).isEqualTo("Confirmado");
        assertThat(Arrays.stream(AgendamentoStatusHistoricoRepository.class.getMethods()).map(java.lang.reflect.Method::getName))
                .noneMatch(nome -> nome.startsWith("delete") || nome.startsWith("remove"));
    }

    @Test
    void exclusaoDeAgendamentoComHistoricoNaoEhPropagada() {
        Agendamento agendamento = criarAgendamento(ana, clienteAna, INICIO, AgendamentoStatus.AGENDADO);
        criarHistorico(agendamento, null, AgendamentoStatus.AGENDADO, null, null);
        entityManager.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agendamento_status_historico WHERE agendamento_id = ?",
                Integer.class, agendamento.getId())).isEqualTo(1);
        Long id = agendamento.getId();
        entityManager.clear();
        Agendamento gerenciado = agendamentos.findByIdAndUsuarioId(id, ana.getId()).orElseThrow();
        assertThatThrownBy(() -> {
            entityManager.remove(gerenciado);
            entityManager.flush();
        }).hasRootCauseInstanceOf(PSQLException.class)
                .hasStackTraceContaining("fk_agendamento_status_historico_agendamento");
    }

    private Usuario criarUsuario() {
        Usuario usuario = new Usuario();
        usuario.setNome("Usuária");
        usuario.setEmail(UUID.randomUUID() + "@exemplo.com");
        usuario.setSenhaHash("hash");
        return usuarios.save(usuario);
    }

    private Cliente criarCliente(Usuario usuario) {
        Cliente cliente = new Cliente();
        cliente.setUsuario(usuario);
        cliente.setNome("Cliente");
        cliente.setTelefone("123");
        return clientes.save(cliente);
    }

    private Servico criarServico(Usuario usuario) {
        Servico servico = new Servico();
        servico.setUsuario(usuario);
        servico.setNome("Serviço");
        servico.setPreco(new BigDecimal("50.00"));
        servico.setDuracaoMinutos(30);
        return servicos.save(servico);
    }

    private Agendamento criarAgendamento(Usuario usuario, Cliente cliente, Instant inicio, AgendamentoStatus status) {
        Agendamento agendamento = new Agendamento();
        agendamento.setUsuario(usuario);
        agendamento.setCliente(cliente);
        agendamento.setDataHoraInicio(inicio);
        assertThat(agendamento.getStatus()).isEqualTo(AgendamentoStatus.AGENDADO);
        agendamento.setStatus(status);
        return agendamentos.save(agendamento);
    }

    private AgendamentoServico criarItem(Agendamento agendamento, Servico servico, String preco, int duracao) {
        AgendamentoServico item = new AgendamentoServico();
        item.setAgendamento(agendamento);
        item.setServico(servico);
        item.setPrecoAplicado(new BigDecimal(preco));
        item.setDuracaoAplicada(duracao);
        return servicosAgendados.save(item);
    }

    private AgendamentoStatusHistorico criarHistorico(Agendamento agendamento, AgendamentoStatus anterior,
            AgendamentoStatus novo, String motivo, Instant data) {
        AgendamentoStatusHistorico historico = new AgendamentoStatusHistorico();
        historico.setAgendamento(agendamento);
        historico.setStatusAnterior(anterior);
        historico.setStatusNovo(novo);
        historico.setMotivo(motivo);
        historico.setAlteradoPorUsuario(agendamento.getUsuario());
        historico.setDataAlteracao(data);
        return historicos.save(historico);
    }
}
