package com.belagest.BelaGest.cliente;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface ClienteRepository extends JpaRepository<Cliente, Long> {

    List<Cliente> findByUsuarioId(Long usuarioId);

    Optional<Cliente> findByIdAndUsuarioId(Long id, Long usuarioId);

    /**
     * Mesma busca de {@link #findByIdAndUsuarioId}, mas com bloqueio de escrita na linha
     * (SELECT ... FOR UPDATE). Serializa operações que dependem do estado da cliente,
     * como a geração da próxima versão da anamnese. Deve ser usado dentro de transação.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cliente c where c.id = :id and c.usuario.id = :usuarioId")
    Optional<Cliente> findComBloqueioByIdAndUsuarioId(@Param("id") Long id,
            @Param("usuarioId") Long usuarioId);
}
