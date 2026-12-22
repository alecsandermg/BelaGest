package com.belagest.BelaGest.financeiro;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.belagest.BelaGest.config.RecorrenciaProperties;

/**
 * Geração diária das despesas recorrentes: uma despesa PENDENTE por recorrência e competência
 * (mês). A ocorrência de um mês passa a existir quando hoje alcança (vencimento - antecedência);
 * exemplo: vencimento dia 10 e antecedência 5 geram no dia 5. Se o job ficou parado, a execução
 * seguinte recupera as ocorrências já devidas (backfill), sempre do início da recorrência
 * até o fim, quando houver, e só para recorrências ativas com categoria ativa. Cada execução
 * gera no máximo belagest.recorrencia.max-ocorrencias-por-execucao ocorrências, das competências
 * mais antigas para as mais novas; o restante segue devido e é retomado na execução seguinte.
 *
 * <p>O job roda sem usuária autenticada: cada ocorrência pertence ao usuario_id da própria
 * recorrência. A idempotência e a segurança contra execuções concorrentes vêm do índice único
 * (despesa_recorrente_id, competencia), usado pelo {@link OcorrenciaRecorrenteGravador}; cada
 * ocorrência é gravada em transação própria e uma falha não interrompe as demais.
 */
@Component
public class GeradorDespesasRecorrentes {

    private static final Logger log = LoggerFactory.getLogger(GeradorDespesasRecorrentes.class);
    private static final ZoneId FUSO_NEGOCIO = ZoneId.of("America/Sao_Paulo");
    private static final int TAMANHO_PAGINA = 100;

    private final DespesaRecorrenteRepository recorrenteRepository;
    private final OcorrenciaRecorrenteGravador gravador;
    private final RecorrenciaProperties propriedades;
    private final Clock clock;

    public GeradorDespesasRecorrentes(DespesaRecorrenteRepository recorrenteRepository,
            OcorrenciaRecorrenteGravador gravador, RecorrenciaProperties propriedades, Clock clock) {
        this.recorrenteRepository = recorrenteRepository;
        this.gravador = gravador;
        this.propriedades = propriedades;
        this.clock = clock;
    }

    /** Execução diária, no horário de America/Sao_Paulo (configurável por belagest.recorrencia.cron). */
    @Scheduled(cron = "${belagest.recorrencia.cron:0 30 2 * * *}", zone = "America/Sao_Paulo")
    public void executarAgendado() {
        int geradas = executar(LocalDate.now(clock.withZone(FUSO_NEGOCIO)));
        log.info("Geração de despesas recorrentes concluída: {} ocorrência(s) criada(s).", geradas);
    }

    /**
     * Gera o que é devido em {@code hoje}, até o limite por execução; devolve quantas ocorrências
     * foram criadas. As devidas são lidas em páginas por cursor (competência, id), da mais antiga
     * para a mais nova. O excedente continua devido e é gerado nas execuções seguintes; uma
     * ocorrência que falha não consome o limite e não trava as demais.
     */
    public int executar(LocalDate hoje) {
        int max = propriedades.maxOcorrenciasPorExecucao();
        int geradas = 0;
        LocalDate cursorCompetencia = LocalDate.of(1, 1, 1);
        long cursorId = 0;
        while (geradas < max) {
            List<Object[]> pagina = recorrenteRepository.proximasOcorrenciasDevidas(hoje, cursorCompetencia,
                    cursorId, Math.min(max - geradas, TAMANHO_PAGINA));
            if (pagina.isEmpty()) {
                break;
            }
            for (Object[] linha : pagina) {
                long recorrenteId = ((Number) linha[0]).longValue();
                LocalDate competencia = (LocalDate) linha[1];
                cursorCompetencia = competencia;
                cursorId = recorrenteId;
                if (gravar(recorrenteId, competencia, hoje)) {
                    geradas++;
                }
            }
        }
        return geradas;
    }

    private boolean gravar(long recorrenteId, LocalDate competencia, LocalDate hoje) {
        try {
            return gravador.gravar(recorrenteId, competencia, hoje);
        }
        catch (RuntimeException ex) {
            // Sem descrição nem valores no log: só identificadores
            log.warn("Falha ao gerar a competência {} da despesa recorrente {}: {}", competencia, recorrenteId,
                    ex.getClass().getSimpleName());
            return false;
        }
    }
}
