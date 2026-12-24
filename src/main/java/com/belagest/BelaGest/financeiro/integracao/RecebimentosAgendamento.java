package com.belagest.BelaGest.financeiro.integracao;

import java.math.BigDecimal;

/**
 * Contrato do módulo financeiro consumido pelo módulo de agendamentos. O financeiro nunca
 * importa classes de agendamento: todas as dependências entre os módulos apontam de
 * agendamento para financeiro.
 *
 * <p>Os métodos exigem uma transação ativa e devem ser chamados depois de adquirir o lock da
 * usuária ({@code AgendaBloqueio}), para que a leitura reflita pagamentos já confirmados.
 */
public interface RecebimentosAgendamento {

    /**
     * Valor líquido recebido de um agendamento da usuária: receitas pagas do agendamento menos
     * os estornos pagos dessas receitas. Receitas pendentes e canceladas não entram.
     * Retorna zero quando não há lançamentos.
     */
    BigDecimal valorLiquidoRecebido(Long usuarioId, Long agendamentoId);

}
