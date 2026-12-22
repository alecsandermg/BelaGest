package com.belagest.BelaGest.financeiro;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.belagest.BelaGest.shared.AgendaBloqueio;
import com.belagest.BelaGest.usuario.Usuario;
import com.belagest.BelaGest.usuario.UsuarioRepository;

/**
 * Cria as categorias padrão de cada usuária no primeiro acesso ao módulo financeiro.
 *
 * <p>Estratégia: o conjunto padrão só é criado quando a usuária ainda não tem nenhuma categoria.
 * Depois disso nunca mais é recriado, então categorias renomeadas ou desativadas continuam como
 * a usuária deixou. A criação roda sob o lock da usuária, relendo a existência depois dele,
 * e o índice único (usuária, tipo, lower(nome)) é a rede de segurança final.
 */
@Component
public class CategoriasPadrao {

    record Padrao(String nome, TipoCategoria tipo) {
    }

    static final List<Padrao> CATEGORIAS = List.of(
            new Padrao("Serviços", TipoCategoria.RECEITA),
            new Padrao("Venda de produtos", TipoCategoria.RECEITA),
            new Padrao("Outros recebimentos", TipoCategoria.RECEITA),
            new Padrao("Aluguel", TipoCategoria.DESPESA),
            new Padrao("Materiais e insumos", TipoCategoria.DESPESA),
            new Padrao("Equipamentos", TipoCategoria.DESPESA),
            new Padrao("Marketing", TipoCategoria.DESPESA),
            new Padrao("Água e energia", TipoCategoria.DESPESA),
            new Padrao("Internet e telefone", TipoCategoria.DESPESA),
            new Padrao("Outros gastos", TipoCategoria.DESPESA));

    private final CategoriaFinanceiraRepository categoriaRepository;
    private final UsuarioRepository usuarioRepository;
    private final AgendaBloqueio agendaBloqueio;

    public CategoriasPadrao(
            CategoriaFinanceiraRepository categoriaRepository,
            UsuarioRepository usuarioRepository,
            AgendaBloqueio agendaBloqueio) {
        this.categoriaRepository = categoriaRepository;
        this.usuarioRepository = usuarioRepository;
        this.agendaBloqueio = agendaBloqueio;
    }

    /** Idempotente. Deve ser chamado dentro de uma transação de leitura e escrita. */
    @Transactional
    public void garantir(Long usuarioId) {
        // Caminho comum, sem lock: a usuária já passou pelo primeiro acesso
        if (categoriaRepository.existsByUsuarioId(usuarioId)) {
            return;
        }
        Usuario proprietaria = agendaBloqueio.bloquear(usuarioId);
        // Outro acesso simultâneo pode ter criado o conjunto enquanto este esperava o lock
        if (categoriaRepository.existsByUsuarioId(usuarioId)) {
            return;
        }
        categoriaRepository.saveAll(CATEGORIAS.stream().map(padrao -> {
            CategoriaFinanceira categoria = new CategoriaFinanceira();
            categoria.setUsuario(proprietaria);
            categoria.setNome(padrao.nome());
            categoria.setTipo(padrao.tipo());
            return categoria;
        }).toList());
    }
}
