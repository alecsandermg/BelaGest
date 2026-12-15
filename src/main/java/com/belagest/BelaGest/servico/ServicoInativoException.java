package com.belagest.BelaGest.servico;

/** Serviço da própria usuária, porém inativo, não pode ser usado em novos agendamentos. */
public class ServicoInativoException extends RuntimeException {

    public ServicoInativoException() {
        super("O serviço selecionado está inativo.");
    }
}
