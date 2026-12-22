package com.belagest.BelaGest.financeiro;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.auth.UsuarioAtual;
import com.belagest.BelaGest.financeiro.dto.CategoriaRelatorioResponse;
import com.belagest.BelaGest.financeiro.dto.LancamentoResponse;
import com.belagest.BelaGest.financeiro.dto.PaginaResponse;
import com.belagest.BelaGest.financeiro.dto.RelatorioCategoriasResponse;
import com.belagest.BelaGest.financeiro.dto.ResumoFinanceiroResponse;

/**
 * Relatórios financeiros da usuária autenticada. O período usa datas civis de America/Sao_Paulo;
 * sem datas, é o mês corrente. O intervalo é inclusivo e limitado a 366 dias.
 */
@Service
public class RelatorioFinanceiroService {

    static final int MAXIMO_DIAS = 366;
    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");

    /** Situação de vencimento de um lançamento pendente em relação a hoje. */
    public enum Vencimento {
        VENCIDO,
        HOJE,
        FUTURO
    }

    private final RelatorioConsultas relatorios;
    private final LancamentoFinanceiroService lancamentos;
    private final UsuarioAtual usuarioAtual;
    private final Clock clock;

    public RelatorioFinanceiroService(RelatorioConsultas relatorios, LancamentoFinanceiroService lancamentos,
            UsuarioAtual usuarioAtual, Clock clock) {
        this.relatorios = relatorios;
        this.lancamentos = lancamentos;
        this.usuarioAtual = usuarioAtual;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ResumoFinanceiroResponse resumo(LocalDate inicio, LocalDate fim) {
        LocalDate hoje = hoje();
        LocalDate[] periodo = periodo(inicio, fim, hoje);
        RelatorioConsultas.Totais t = relatorios.totais(usuarioAtual.id(), periodo[0], periodo[1], hoje);
        return new ResumoFinanceiroResponse(periodo[0], periodo[1], t.receita(), t.despesas(), t.estornos(),
                t.receita().subtract(t.despesas()).subtract(t.estornos()), t.aReceber(), t.aPagar(),
                t.aReceberVencido(), t.aPagarVencido());
    }

    @Transactional(readOnly = true)
    public RelatorioCategoriasResponse categorias(LocalDate inicio, LocalDate fim) {
        LocalDate[] periodo = periodo(inicio, fim, hoje());
        var itens = relatorios.categorias(usuarioAtual.id(), periodo[0], periodo[1]).stream()
                .map(l -> new CategoriaRelatorioResponse(l.categoriaId(), l.nome(), TipoCategoria.valueOf(l.tipo()),
                        l.total(), l.estornos(), l.total().subtract(l.estornos())))
                .toList();
        return new RelatorioCategoriasResponse(periodo[0], periodo[1], itens);
    }

    /**
     * Receitas pendentes (a receber) ou despesas pendentes (a pagar), opcionalmente apenas as
     * vencidas, as que vencem hoje ou as futuras.
     */
    @Transactional(readOnly = true)
    public PaginaResponse<LancamentoResponse> pendentes(TipoLancamento tipo, Vencimento vencimento,
            Long categoriaId, Long clienteId, int pagina, int tamanho, String ordenarPor, String direcao) {
        LocalDate hoje = hoje();
        LocalDate de = null;
        LocalDate ate = null;
        if (vencimento == Vencimento.VENCIDO) {
            ate = hoje.minusDays(1);
        }
        else if (vencimento == Vencimento.HOJE) {
            de = hoje;
            ate = hoje;
        }
        else if (vencimento == Vencimento.FUTURO) {
            de = hoje.plusDays(1);
        }
        LancamentoFiltro filtro = new LancamentoFiltro(tipo, StatusLancamento.PENDENTE, categoriaId, clienteId,
                null, de, ate, null, null);
        // Sem ordenação explícita, o mais atrasado primeiro
        String campo = ordenarPor == null || ordenarPor.isBlank() ? "dataVencimento" : ordenarPor;
        return lancamentos.listar(filtro, pagina, tamanho, campo, direcao);
    }

    private LocalDate[] periodo(LocalDate inicio, LocalDate fim, LocalDate hoje) {
        if (inicio == null && fim == null) {
            return new LocalDate[] { hoje.withDayOfMonth(1), hoje.withDayOfMonth(hoje.lengthOfMonth()) };
        }
        if (inicio == null || fim == null) {
            throw new LancamentoInvalidoException("Informe inicio e fim juntos, ou nenhum dos dois.");
        }
        if (inicio.isAfter(fim)) {
            throw new LancamentoInvalidoException("O período é inválido: início posterior ao fim.");
        }
        if (ChronoUnit.DAYS.between(inicio, fim) + 1 > MAXIMO_DIAS) {
            throw new LancamentoInvalidoException("O período deve ter no máximo " + MAXIMO_DIAS + " dias.");
        }
        return new LocalDate[] { inicio, fim };
    }

    private LocalDate hoje() {
        return LocalDate.now(clock.withZone(FUSO_NEGOCIO));
    }
}
