package com.belagest.BelaGest.shared;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

/**
 * Registro de operações compostas já executadas, por usuária e chave (tabela operacao_idempotente).
 * Deve ser usado depois do lock da usuária, dentro da transação da própria operação: o registro
 * é confirmado ou desfeito junto com ela.
 */
@Component
public class IdempotenciaOperacoes {

    public record Registro(String operacao, String impressao, Long recursoId) {
    }

    private final EntityManager entityManager;

    public IdempotenciaOperacoes(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Optional<Registro> buscar(Long usuarioId, UUID chave) {
        @SuppressWarnings("unchecked")
        List<Object[]> linhas = entityManager.createNativeQuery("""
                SELECT operacao, impressao, recurso_id FROM operacao_idempotente
                WHERE usuario_id = :usuarioId AND chave = :chave""")
                .setParameter("usuarioId", usuarioId)
                .setParameter("chave", chave)
                .getResultList();
        return linhas.stream()
                .map(l -> new Registro((String) l[0], ((String) l[1]).trim(), ((Number) l[2]).longValue()))
                .findFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Long usuarioId, UUID chave, String operacao, String impressao, Long recursoId) {
        entityManager.createNativeQuery("""
                INSERT INTO operacao_idempotente (usuario_id, chave, operacao, impressao, recurso_id)
                VALUES (:usuarioId, :chave, :operacao, :impressao, :recursoId)""")
                .setParameter("usuarioId", usuarioId)
                .setParameter("chave", chave)
                .setParameter("operacao", operacao)
                .setParameter("impressao", impressao)
                .setParameter("recursoId", recursoId)
                .executeUpdate();
    }

    /** Impressão digital (SHA-256 hexadecimal) de uma requisição, a partir de suas partes canônicas. */
    public static String impressao(List<String> partes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String parte : partes) {
                digest.update(parte.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
