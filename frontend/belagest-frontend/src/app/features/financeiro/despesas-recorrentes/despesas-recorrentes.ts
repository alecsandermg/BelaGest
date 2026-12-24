import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { ehDataCivil, formatarDataHoraSP, hojeSP, formatarDataCivil } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { errosDeCampos } from '../financeiro-erros';
import { formatarMoeda, mesAtual } from '../financeiro-periodo';
import {
  DespesaRecorrente,
  DespesaRecorrenteRequest,
  DespesaRecorrenteService,
  mensagemDeErroRecorrente,
} from '../despesa-recorrente.service';
import { CategoriaFinanceira } from '../lancamento.model';
import { LancamentoService } from '../lancamento.service';

/** Backend default advance period. */
export const ANTECEDENCIA_PADRAO = 5;

type Campo =
  | 'descricao'
  | 'valor'
  | 'categoriaId'
  | 'diaVencimento'
  | 'antecedenciaDias'
  | 'dataInicio'
  | 'dataFim';

type Filtro = 'TODAS' | 'ATIVAS' | 'INATIVAS';

const nomeNaoVazio: ValidatorFn = (c: AbstractControl): ValidationErrors | null =>
  typeof c.value === 'string' && c.value.length > 0 && !c.value.trim() ? { required: true } : null;

const valorValido: ValidatorFn = (c) => {
  const v = c.value;
  if (v === null || v === '') return null;
  return typeof v === 'number' &&
    Number.isFinite(v) &&
    v > 0 &&
    v < 100000000 &&
    /^\d+(\.\d{1,2})?$/.test(String(v))
    ? null
    : { valor: true };
};

const inteiroEntre =
  (min: number, max: number): ValidatorFn =>
  (c) => {
    const v = c.value;
    if (v === null || v === '') return null;
    return typeof v === 'number' && Number.isInteger(v) && v >= min && v <= max ? null : { faixa: true };
  };

const dataValida: ValidatorFn = (c) => (!c.value || ehDataCivil(c.value) ? null : { data: true });

const MENSAGENS: Record<Campo, Record<string, string>> = {
  descricao: {
    required: 'A descrição é obrigatória.',
    maxlength: 'A descrição deve ter no máximo 150 caracteres.',
  },
  valor: {
    required: 'O valor é obrigatório.',
    valor: 'Informe um valor maior que zero, com até 8 dígitos inteiros e 2 casas decimais.',
  },
  categoriaId: { required: 'Selecione uma categoria de despesa.' },
  diaVencimento: {
    required: 'O dia de vencimento é obrigatório.',
    faixa: 'O dia de vencimento deve estar entre 1 e 28.',
  },
  antecedenciaDias: { faixa: 'A antecedência deve estar entre 0 e 28 dias.' },
  dataInicio: {
    required: 'A data de início é obrigatória.',
    data: 'Informe uma data de início válida.',
  },
  dataFim: {
    data: 'Informe uma data final válida.',
    ordem: 'A data final não pode ser anterior à data de início.',
  },
};

const dataFimDepoisDoInicio: ValidatorFn = (group) => {
  const inicio = group.get('dataInicio')?.value as string;
  const fim = group.get('dataFim')?.value as string;
  return ehDataCivil(inicio) && ehDataCivil(fim) && fim < inicio ? { ordem: true } : null;
};

@Component({
  selector: 'app-despesas-recorrentes',
  imports: [ReactiveFormsModule],
  templateUrl: './despesas-recorrentes.html',
  styleUrl: './despesas-recorrentes.scss',
})
export class DespesasRecorrentes implements OnInit {
  private readonly service = inject(DespesaRecorrenteService);
  private readonly lancamentoService = inject(LancamentoService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private redirecionando = false;

  protected readonly formatarMoeda = formatarMoeda;
  protected readonly formatarData = formatarDataCivil;
  protected readonly formatarDataHora = formatarDataHoraSP;
  protected readonly filtros: { valor: Filtro; rotulo: string }[] = [
    { valor: 'TODAS', rotulo: 'Todas' },
    { valor: 'ATIVAS', rotulo: 'Ativas' },
    { valor: 'INATIVAS', rotulo: 'Inativas' },
  ];
  protected readonly filtro = signal<Filtro>('TODAS');

  protected readonly itens = signal<DespesaRecorrente[]>([]);
  protected readonly loading = signal(true);
  protected readonly erro = signal<string | null>(null);
  protected readonly mensagem = signal<string | null>(null);
  protected readonly categorias = signal<CategoriaFinanceira[]>([]);
  protected readonly categoriasErro = signal(false);
  protected readonly categoriasAtivas = computed(() =>
    this.categorias().filter((c) => c.ativa && c.tipo === 'DESPESA'),
  );

  /** 'novo' while creating, the id while editing, null when the form is closed. */
  protected readonly formAberto = signal<'novo' | number | null>(null);
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly erroForm = signal<string | null>(null);
  protected readonly form = new FormGroup(
    {
      descricao: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, nomeNaoVazio, Validators.maxLength(150)],
      }),
      valor: new FormControl<number | null>(null, [Validators.required, valorValido]),
      categoriaId: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
      diaVencimento: new FormControl<number | null>(null, [Validators.required, inteiroEntre(1, 28)]),
      antecedenciaDias: new FormControl<number | null>(ANTECEDENCIA_PADRAO, [inteiroEntre(0, 28)]),
      dataInicio: new FormControl('', { nonNullable: true, validators: [Validators.required, dataValida] }),
      dataFim: new FormControl('', { nonNullable: true, validators: [dataValida] }),
    },
    { validators: [dataFimDepoisDoInicio] },
  );

  protected readonly confirmandoId = signal<number | null>(null);
  protected readonly processandoId = signal<number | null>(null);
  protected readonly erroLinha = signal<{ id: number; mensagem: string } | null>(null);

  ngOnInit(): void {
    this.carregar();
    this.lancamentoService
      .categorias('DESPESA')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => this.categorias.set(c),
        error: (error: unknown) => {
          this.categoriasErro.set(true);
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected selecionarFiltro(filtro: Filtro): void {
    if (filtro === this.filtro()) return;
    this.filtro.set(filtro);
    this.carregar();
  }

  protected carregar(): void {
    this.loading.set(true);
    this.erro.set(null);
    const ativa = { TODAS: undefined, ATIVAS: true, INATIVAS: false }[this.filtro()];
    this.service
      .listar(ativa)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (itens) => this.itens.set(itens),
        error: (error: unknown) => {
          this.itens.set([]);
          this.erro.set(mensagemDeErroRecorrente(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  /** "03/2026" from the first day of the competence month. */
  protected competencia(data: string): string {
    return `${data.slice(5, 7)}/${data.slice(0, 4)}`;
  }

  // ---------- Formulário ----------

  protected novo(): void {
    this.mensagem.set(null);
    this.confirmandoId.set(null);
    this.resetarForm({
      descricao: '',
      valor: null,
      categoriaId: '',
      diaVencimento: null,
      antecedenciaDias: ANTECEDENCIA_PADRAO,
      dataInicio: hojeSP(),
      dataFim: '',
    });
    this.formAberto.set('novo');
  }

  protected editar(r: DespesaRecorrente): void {
    this.mensagem.set(null);
    this.confirmandoId.set(null);
    this.resetarForm({
      descricao: r.descricao,
      valor: r.valor,
      // An inactive category is refused by the backend: the user has to choose an active one
      categoriaId: this.categoriasAtivas().some((c) => c.id === r.categoriaId) ? String(r.categoriaId) : '',
      diaVencimento: r.diaVencimento,
      antecedenciaDias: r.antecedenciaDias,
      dataInicio: r.competenciaInicio,
      // The response holds the first day of the last competence; the request wants a date that includes its due date
      dataFim: r.competenciaFim ? mesAtual(r.competenciaFim).fim : '',
    });
    this.formAberto.set(r.id);
  }

  protected fecharForm(): void {
    if (this.saving()) return;
    this.formAberto.set(null);
  }

  private resetarForm(valores: {
    descricao: string;
    valor: number | null;
    categoriaId: string;
    diaVencimento: number | null;
    antecedenciaDias: number | null;
    dataInicio: string;
    dataFim: string;
  }): void {
    this.form.reset(valores);
    this.submitted.set(false);
    this.erroForm.set(null);
  }

  protected mostrarErro(campo: Campo): boolean {
    const control = this.form.controls[campo];
    return control.invalid && (control.touched || this.submitted());
  }

  protected erroDe(campo: Campo): string {
    const erros = { ...(this.form.controls[campo].errors ?? {}) };
    if (campo === 'dataFim' && this.form.errors?.['ordem']) erros['ordem'] = true;
    if (typeof erros['server'] === 'string') return erros['server'];
    const chave = Object.keys(erros).find((k) => MENSAGENS[campo][k]);
    return chave ? MENSAGENS[campo][chave] : '';
  }

  protected temErro(campo: Campo): boolean {
    return this.mostrarErro(campo) || (campo === 'dataFim' && !!this.form.errors?.['ordem'] && this.submitted());
  }

  protected salvar(): void {
    if (this.saving()) return;
    this.submitted.set(true);
    this.erroForm.set(null);
    this.form.markAllAsTouched();
    if (this.form.invalid) return;

    const v = this.form.getRawValue();
    const dados: DespesaRecorrenteRequest = {
      descricao: v.descricao.trim(),
      valor: v.valor as number,
      categoriaId: Number(v.categoriaId),
      diaVencimento: v.diaVencimento as number,
      antecedenciaDias: v.antecedenciaDias ?? ANTECEDENCIA_PADRAO,
      dataInicio: v.dataInicio,
    };
    if (v.dataFim) dados.dataFim = v.dataFim;

    const aberto = this.formAberto();
    this.saving.set(true);
    const requisicao =
      typeof aberto === 'number' ? this.service.atualizar(aberto, dados) : this.service.criar(dados);
    requisicao
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: () => {
          this.formAberto.set(null);
          this.mensagem.set(
            typeof aberto === 'number'
              ? 'Despesa recorrente atualizada. As despesas já geradas não foram alteradas.'
              : 'Despesa recorrente criada.',
          );
          this.carregar();
        },
        error: (error: unknown) => {
          // The form stays open with the user's data
          this.erroForm.set(mensagemDeErroRecorrente(error, 'salvar'));
          this.tratarSessaoExpirada(error);
          for (const e of errosDeCampos(error)) {
            const control = this.form.get(e.field);
            if (control) {
              control.setErrors({ ...control.errors, server: e.message });
              control.markAsTouched();
            }
          }
        },
      });
  }

  // ---------- Desativação ----------

  protected pedirDesativacao(id: number): void {
    this.mensagem.set(null);
    this.erroLinha.set(null);
    this.formAberto.set(null);
    this.confirmandoId.set(id);
  }

  protected cancelarDesativacao(): void {
    if (this.processandoId() !== null) return;
    this.confirmandoId.set(null);
    this.erroLinha.set(null);
  }

  protected confirmarDesativacao(r: DespesaRecorrente): void {
    if (this.processandoId() !== null) return;
    this.erroLinha.set(null);
    this.processandoId.set(r.id);
    this.service
      .desativar(r.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processandoId.set(null)),
      )
      .subscribe({
        next: () => {
          this.confirmandoId.set(null);
          this.mensagem.set(
            'Despesa recorrente desativada. As despesas pendentes já geradas continuam como estão.',
          );
          this.carregar();
        },
        error: (error: unknown) => {
          this.erroLinha.set({ id: r.id, mensagem: mensagemDeErroRecorrente(error, 'desativar') });
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
