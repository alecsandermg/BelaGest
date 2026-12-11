package com.belagest.BelaGest.servico;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ServicoRepository extends JpaRepository<Servico, Long> {

    List<Servico> findByUsuarioId(Long usuarioId);

    List<Servico> findByUsuarioIdAndAtivo(Long usuarioId, boolean ativo);

    Optional<Servico> findByIdAndUsuarioId(Long id, Long usuarioId);
}
