import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, ValidatorFn, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { errosDeCampos } from '../financeiro-erros';
import { TipoCategoria } from '../financeiro.model';
import { CategoriaService, mensagemDeErroCategoria } from '../categoria.service';
import { CategoriaFinanceira } from '../lancamento.model';

const nomeValido: ValidatorFn = (c) =>
  typeof c.value === 'string' && c.value.length > 0 && !c.value.trim() ? { required: true } : null;

const validadoresDeNome = [Validators.required, nomeValido, Validators.maxLength(80)];

const MENSAGENS: Record<string, string> = {
  required: 'O nome é obrigatório.',
  maxlength: 'O nome deve ter no máximo 80 caracteres.',
};

@Component({
  selector: 'app-categorias',
  imports: [ReactiveFormsModule],
  templateUrl: './categorias.html',
  styleUrl: './categorias.scss',
})
export class Categorias implements OnInit {
  private readonly service = inject(CategoriaService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private redirecionando = false;

  protected readonly tipos: { valor: TipoCategoria; rotulo: string }[] = [
    { valor: 'RECEITA', rotulo: 'Receitas' },
    { valor: 'DESPESA', rotulo: 'Despesas' },
  ];

  protected readonly tipo = signal<TipoCategoria>('RECEITA');
  protected readonly mostrarInativas = signal(true);
  protected readonly categorias = signal<CategoriaFinanceira[]>([]);
  protected readonly loading = signal(true);
  protected readonly erro = signal<string | null>(null);

  protected readonly doTipo = computed(() =>
    this.ordenar(this.categorias().filter((c) => c.tipo === this.tipo())),
  );
  protected readonly visiveis = computed(() =>
    this.doTipo().filter((c) => this.mostrarInativas() || c.ativa),
  );
  protected readonly rotuloTipo = computed(() =>
    this.tipo() === 'RECEITA' ? 'receita' : 'despesa',
  );

  protected readonly novoNome = new FormControl('', { nonNullable: true, validators: validadoresDeNome });
  protected readonly criando = signal(false);
  protected readonly erroCriacao = signal<string | null>(null);
  protected readonly tentouCriar = signal(false);

  protected readonly edicaoNome = new FormControl('', { nonNullable: true, validators: validadoresDeNome });
  protected readonly editandoId = signal<number | null>(null);
  protected readonly confirmandoId = signal<number | null>(null);
  protected readonly processandoId = signal<number | null>(null);
  protected readonly erroLinha = signal<{ id: number; mensagem: string } | null>(null);
  protected readonly mensagem = signal<string | null>(null);

  ngOnInit(): void {
    this.carregar();
  }

  /** One request with every category; switching type or hiding inactive ones is client-side. */
  protected carregar(): void {
    this.loading.set(true);
    this.erro.set(null);
    this.service
      .listar(undefined, true)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (c) => this.categorias.set(c),
        error: (error: unknown) => {
          this.erro.set(mensagemDeErroCategoria(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected selecionarTipo(tipo: TipoCategoria): void {
    if (tipo === this.tipo()) return;
    this.tipo.set(tipo);
    this.cancelarEdicao();
    this.confirmandoId.set(null);
    this.erroCriacao.set(null);
    this.tentouCriar.set(false);
    this.novoNome.reset('');
  }

  protected alternarInativas(event: Event): void {
    this.mostrarInativas.set((event.target as HTMLInputElement).checked);
  }

  protected erroDeNome(control: FormControl<string>): string {
    const chave = Object.keys(control.errors ?? {}).find((k) => MENSAGENS[k]);
    return chave ? MENSAGENS[chave] : '';
  }

  protected mostrarErroNovo(): boolean {
    return this.novoNome.invalid && (this.novoNome.touched || this.tentouCriar());
  }

  // ---------- Criação ----------

  protected criar(): void {
    if (this.criando()) return;
    this.tentouCriar.set(true);
    this.erroCriacao.set(null);
    this.mensagem.set(null);
    this.novoNome.markAsTouched();
    if (this.novoNome.invalid) return;

    this.criando.set(true);
    this.service
      .criar({ nome: this.novoNome.value.trim(), tipo: this.tipo() })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.criando.set(false)),
      )
      .subscribe({
        next: (c) => {
          this.categorias.update((lista) => this.ordenar([...lista, c]));
          this.novoNome.reset('');
          this.tentouCriar.set(false);
          this.mensagem.set(`Categoria “${c.nome}” criada.`);
        },
        error: (error: unknown) => {
          const campoNome = errosDeCampos(error).find((e) => e.field === 'nome');
          this.erroCriacao.set(campoNome?.message ?? mensagemDeErroCategoria(error, 'criar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  // ---------- Renomeação ----------

  protected editar(c: CategoriaFinanceira): void {
    this.mensagem.set(null);
    this.erroLinha.set(null);
    this.confirmandoId.set(null);
    this.edicaoNome.reset(c.nome);
    this.editandoId.set(c.id);
  }

  protected cancelarEdicao(): void {
    if (this.processandoId() !== null) return;
    this.editandoId.set(null);
    this.erroLinha.set(null);
  }

  protected salvarEdicao(c: CategoriaFinanceira): void {
    if (this.processandoId() !== null) return;
    this.erroLinha.set(null);
    this.edicaoNome.markAsTouched();
    if (this.edicaoNome.invalid) return;
    this.processandoId.set(c.id);
    this.service
      .renomear(c.id, { nome: this.edicaoNome.value.trim() })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processandoId.set(null)),
      )
      .subscribe({
        next: (atualizada) => {
          this.substituir(atualizada);
          this.editandoId.set(null);
          this.mensagem.set('Categoria renomeada.');
        },
        error: (error: unknown) => {
          this.erroLinha.set({ id: c.id, mensagem: mensagemDeErroCategoria(error, 'renomear') });
          this.tratarSessaoExpirada(error);
        },
      });
  }

  // ---------- Ativação ----------

  protected ativar(c: CategoriaFinanceira): void {
    this.alterarAtivacao(c, true);
  }

  protected pedirDesativacao(c: CategoriaFinanceira): void {
    this.mensagem.set(null);
    this.erroLinha.set(null);
    this.editandoId.set(null);
    this.confirmandoId.set(c.id);
  }

  protected cancelarDesativacao(): void {
    if (this.processandoId() !== null) return;
    this.confirmandoId.set(null);
    this.erroLinha.set(null);
  }

  protected confirmarDesativacao(c: CategoriaFinanceira): void {
    this.alterarAtivacao(c, false);
  }

  private alterarAtivacao(c: CategoriaFinanceira, ativa: boolean): void {
    if (this.processandoId() !== null) return;
    this.erroLinha.set(null);
    this.mensagem.set(null);
    this.processandoId.set(c.id);
    this.service
      .alterarAtivacao(c.id, ativa)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processandoId.set(null)),
      )
      .subscribe({
        next: (atualizada) => {
          this.substituir(atualizada);
          this.confirmandoId.set(null);
          this.mensagem.set(ativa ? 'Categoria ativada.' : 'Categoria desativada.');
        },
        error: (error: unknown) => {
          // Stays on the confirmation so the user reads why (e.g. active recurring expense)
          this.erroLinha.set({ id: c.id, mensagem: mensagemDeErroCategoria(error, 'alterar') });
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private substituir(atualizada: CategoriaFinanceira): void {
    this.categorias.update((lista) =>
      this.ordenar(lista.map((c) => (c.id === atualizada.id ? atualizada : c))),
    );
  }

  private ordenar(lista: CategoriaFinanceira[]): CategoriaFinanceira[] {
    return [...lista].sort(
      (a, b) => a.tipo.localeCompare(b.tipo) || a.nome.localeCompare(b.nome, 'pt-BR'),
    );
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
