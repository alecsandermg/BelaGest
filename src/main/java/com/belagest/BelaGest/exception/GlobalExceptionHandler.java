package com.belagest.BelaGest.exception;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.belagest.BelaGest.anamnese.AnamneseInvalidaException;
import com.belagest.BelaGest.anamnese.AnamneseNaoEncontradaException;
import com.belagest.BelaGest.agendamento.AgendamentoComValorRecebidoException;
import com.belagest.BelaGest.agendamento.AgendamentoInvalidoException;
import com.belagest.BelaGest.agendamento.AgendamentoNaoEditavelException;
import com.belagest.BelaGest.agendamento.AgendamentoNaoEncontradoException;
import com.belagest.BelaGest.agendamento.AgendamentoSobrepostoException;
import com.belagest.BelaGest.agendamento.AgendamentoTotalAbaixoDoRecebidoException;
import com.belagest.BelaGest.agendamento.DataHoraAgendamentoInvalidaException;
import com.belagest.BelaGest.agendamento.TransicaoStatusInvalidaException;
import com.belagest.BelaGest.auth.CredenciaisInvalidasException;
import com.belagest.BelaGest.cliente.ClienteComAnamneseException;
import com.belagest.BelaGest.cliente.ClienteNaoEncontradoException;
import com.belagest.BelaGest.exception.ApiErrorResponse.CampoErro;
import com.belagest.BelaGest.financeiro.CategoriaEmUsoException;
import com.belagest.BelaGest.financeiro.CategoriaNaoEncontradaException;
import com.belagest.BelaGest.financeiro.CategoriaNomeDuplicadoException;
import com.belagest.BelaGest.financeiro.CategoriaTipoImutavelException;
import com.belagest.BelaGest.financeiro.DespesaRecorrenteNaoEncontradaException;
import com.belagest.BelaGest.financeiro.LancamentoConflitoException;
import com.belagest.BelaGest.financeiro.LancamentoInvalidoException;
import com.belagest.BelaGest.financeiro.LancamentoNaoEncontradoException;
import com.belagest.BelaGest.financeiro.ReferenciaNaoEncontradaException;
import com.belagest.BelaGest.shared.ChaveIdempotenciaInvalidaException;
import com.belagest.BelaGest.shared.ChaveIdempotenciaReutilizadaException;
import com.belagest.BelaGest.servico.ServicoAlteracaoConflitanteException;
import com.belagest.BelaGest.servico.ServicoInativoException;
import com.belagest.BelaGest.servico.ServicoNaoEncontradoException;
import com.belagest.BelaGest.servico.ServicoPrecoAbaixoDoRecebidoException;
import com.belagest.BelaGest.usuario.EmailJaCadastradoException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Estende ResponseEntityExceptionHandler para manter o tratamento padrão do
 * Spring MVC (404, 405, 415 etc.), apenas padronizando o corpo da resposta.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    // Nome atual (migration V2) e nome gerado automaticamente pelo PostgreSQL na V1
    private static final Set<String> CONSTRAINTS_EMAIL_UNICO =
            Set.of("uk_usuario_email", "usuario_email_key");

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {

        List<CampoErro> campos = ex.getBindingResult().getFieldErrors().stream()
                .map(erro -> new CampoErro(erro.getField(), erro.getDefaultMessage()))
                .toList();

        return resposta(
                HttpStatus.BAD_REQUEST,
                headers,
                "Dados inválidos. Verifique os campos informados.",
                campos,
                caminho(request));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {

        // A mensagem original pode conter trechos do corpo enviado (ex.: senha)
        log.warn("Corpo da requisição ilegível em {}: {}",
                caminho(request), ex.getClass().getSimpleName());

        return resposta(
                HttpStatus.BAD_REQUEST,
                headers,
                "Corpo da requisição inválido ou malformado.",
                null,
                caminho(request));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request) {

        if (statusCode.is5xxServerError()) {
            log.error("Erro do framework em {}", caminho(request), ex);
        }

        String mensagem = ex instanceof ResponseStatusException rse
                && rse.getReason() != null
                        ? rse.getReason()
                        : mensagemPadrao(statusCode);

        return resposta(statusCode, headers, mensagem, null, caminho(request));
    }

    @ExceptionHandler(CredenciaisInvalidasException.class)
    public ResponseEntity<Object> handleCredenciaisInvalidas(
            CredenciaisInvalidasException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.UNAUTHORIZED,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(EmailJaCadastradoException.class)
    public ResponseEntity<Object> handleEmailJaCadastrado(
            EmailJaCadastradoException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.CONFLICT,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(ClienteNaoEncontradoException.class)
    public ResponseEntity<Object> handleClienteNaoEncontrado(
            ClienteNaoEncontradoException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.NOT_FOUND,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(ServicoNaoEncontradoException.class)
    public ResponseEntity<Object> handleServicoNaoEncontrado(
            ServicoNaoEncontradoException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.NOT_FOUND,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler({
            CategoriaNaoEncontradaException.class,
            DespesaRecorrenteNaoEncontradaException.class,
            LancamentoNaoEncontradoException.class,
            ReferenciaNaoEncontradaException.class })
    public ResponseEntity<Object> handleCategoriaNaoEncontrada(
            RuntimeException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.NOT_FOUND,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(AgendamentoNaoEncontradoException.class)
    public ResponseEntity<Object> handleAgendamentoNaoEncontrado(
            AgendamentoNaoEncontradoException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.NOT_FOUND,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler({
            AgendamentoSobrepostoException.class,
            TransicaoStatusInvalidaException.class,
            AgendamentoNaoEditavelException.class,
            ServicoAlteracaoConflitanteException.class,
            AgendamentoTotalAbaixoDoRecebidoException.class,
            AgendamentoComValorRecebidoException.class,
            ChaveIdempotenciaReutilizadaException.class,
            ServicoPrecoAbaixoDoRecebidoException.class,
            CategoriaNomeDuplicadoException.class,
            CategoriaEmUsoException.class,
            LancamentoConflitoException.class })
    public ResponseEntity<Object> handleConflitoDeAgenda(
            RuntimeException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.CONFLICT,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler({
            AgendamentoInvalidoException.class,
            DataHoraAgendamentoInvalidaException.class,
            ServicoInativoException.class,
            ChaveIdempotenciaInvalidaException.class,
            CategoriaTipoImutavelException.class,
            LancamentoInvalidoException.class })
    public ResponseEntity<Object> handleAgendamentoInvalido(
            RuntimeException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.BAD_REQUEST,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(ClienteComAnamneseException.class)
    public ResponseEntity<Object> handleClienteComAnamnese(
            ClienteComAnamneseException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.CONFLICT,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(AnamneseNaoEncontradaException.class)
    public ResponseEntity<Object> handleAnamneseNaoEncontrada(
            AnamneseNaoEncontradaException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.NOT_FOUND,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(AnamneseInvalidaException.class)
    public ResponseEntity<Object> handleAnamneseInvalida(
            AnamneseInvalidaException ex,
            HttpServletRequest request) {

        return resposta(
                HttpStatus.BAD_REQUEST,
                null,
                ex.getMessage(),
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrityViolation(
            DataIntegrityViolationException ex,
            HttpServletRequest request) {

        if (violaEmailUnico(ex)) {
            // Cadastros simultâneos com o mesmo e-mail
            return resposta(
                    HttpStatus.CONFLICT,
                    null,
                    new EmailJaCadastradoException().getMessage(),
                    null,
                    request.getRequestURI());
        }

        // A mensagem do banco pode conter dados da linha (inclusive o hash da senha)
        log.warn("Violação de integridade de dados em {}: causa={}, sqlState={}",
                request.getRequestURI(),
                causaRaiz(ex).getClass().getName(),
                sqlState(ex));

        return resposta(
                HttpStatus.BAD_REQUEST,
                null,
                "Os dados informados violam uma restrição de integridade.",
                null,
                request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleErroInesperado(
            Exception ex,
            HttpServletRequest request) throws Exception {

        // Erros de segurança devem ser tratados pelo Spring Security
        if (ex instanceof AccessDeniedException
                || ex instanceof AuthenticationException) {
            throw ex;
        }

        log.error("Erro inesperado em {} {}",
                request.getMethod(), request.getRequestURI(), ex);

        return resposta(
                HttpStatus.INTERNAL_SERVER_ERROR,
                null,
                "Erro interno do servidor.",
                null,
                request.getRequestURI());
    }

    private boolean violaEmailUnico(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {

            if (t instanceof org.hibernate.exception.ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && CONSTRAINTS_EMAIL_UNICO.contains(
                            cve.getConstraintName().toLowerCase())) {
                return true;
            }

            if (t instanceof SQLException sql
                    && SQLSTATE_UNIQUE_VIOLATION.equals(sql.getSQLState())
                    && sql.getMessage() != null) {

                String mensagem = sql.getMessage().toLowerCase();

                for (String constraint : CONSTRAINTS_EMAIL_UNICO) {
                    if (mensagem.contains("\"" + constraint + "\"")) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private Throwable causaRaiz(Throwable ex) {
        Throwable atual = ex;
        while (atual.getCause() != null && atual.getCause() != atual) {
            atual = atual.getCause();
        }
        return atual;
    }

    private String sqlState(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private String mensagemPadrao(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> "Recurso não encontrado.";
            case 405 -> "Método HTTP não suportado para este recurso.";
            case 406 -> "Formato de resposta não aceito.";
            case 415 -> "Tipo de conteúdo não suportado.";
            default -> status.is5xxServerError()
                    ? "Erro interno do servidor."
                    : "Requisição inválida.";
        };
    }

    private String caminho(WebRequest request) {
        return request instanceof ServletWebRequest servletRequest
                ? servletRequest.getRequest().getRequestURI()
                : "";
    }

    private ResponseEntity<Object> resposta(
            HttpStatusCode status,
            HttpHeaders headersOriginais,
            String mensagem,
            List<CampoErro> campos,
            String path) {

        HttpHeaders headers = new HttpHeaders();
        if (headersOriginais != null) {
            headers.addAll(headersOriginais);
        }
        // Content-Type fixo evita nova negociação (e falha) com Accept incompatível
        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpStatus httpStatus = HttpStatus.resolve(status.value());
        String error = httpStatus != null ? httpStatus.getReasonPhrase() : "Error";

        ApiErrorResponse corpo = new ApiErrorResponse(
                status.value(), error, mensagem, path, campos);

        return ResponseEntity.status(status).headers(headers).body(corpo);
    }
}
