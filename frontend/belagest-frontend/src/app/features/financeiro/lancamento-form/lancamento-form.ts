import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  OnInit,
  output,
  signal,
} from '@angular/core';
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
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import {
  ehDataCivil,
  formatarDataHoraSP,
  hojeSP,
  paraIsoSP,
  somarDias,
} from '../../agendamentos/agendamento-datas';
import { Agendamento } from '../../agendamentos/agendamento.model';
import { AgendamentoService, naoAutorizado } from '../../agendamentos/agendamento.service';
import { recebidoLiquido, saldoRestante } from '../../agendamentos/agendamento-saldo';
import { Cliente } from '../../clientes/cliente.model';
import { ClienteService } from '../../clientes/cliente.service';
import { FormaPagamento, Lancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import {
  CategoriaFinanceira,
  ehPendente,
  FORMA_ROTULOS,
  FORMAS_PAGAMENTO,
  LancamentoEdicaoRequest,
  LancamentoRequest,
  TIPO_ROTULOS,
} from '../lancamento.model';
import {
  ChaveIdempotente,
  LancamentoService,
  mensagemDeErroLancamento,
} from '../lancamento.service';

/** Appointments offered for linking: this many days back and ahead (the API lists by period). */
export const JANELA_AGENDAMENTOS_DIAS = 90;

type Campo =
  | 'descricao'
  | 'valor'
  | 'categoriaId'
  | 'observacoes'
  | 'dataVencimento'
  | 'dataPagamento'
  | 'formaPagamento'
  | 'clienteId'
  | 'agendamentoId';

type Vinculo = 'NENHUM' | 'CLIENTE' | 'AGENDAMENTO';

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

const dataValida: ValidatorFn = (c) =>
  !c.value || ehDataCivil(c.value) ? null : { data: true };

const naoFutura: ValidatorFn = (c) =>
  c.value && ehDataCivil(c.value) && c.value > hojeSP() ? { futura: true } : null;

const emCentavos = (valor: number): number => Math.round(valor * 100);

const MENSAGENS: Record<Campo, Record<string, string>> = {
  descricao: {
    required: 'A descrição é obrigatória.',
    maxlength: 'A descrição deve ter no máximo 150 caracteres.',
  },
  valor: {
    required: 'O valor é obrigatório.',
    saldo: 'O valor não pode ultrapassar o saldo restante do atendimento.',
    valor: 'Informe um valor maior que zero, com até 8 dígitos inteiros e 2 casas decimais.',
  },
  categoriaId: { required: 'Selecione uma categoria.' },
  observacoes: { maxlength: 'As observações devem ter no máximo 1000 caracteres.' },
  dataVencimento: {
    required: 'A data de vencimento é obrigatória.',
    data: 'Informe uma data de vencimento válida.',
  },
  dataPagamento: {
    required: 'A data do pagamento é obrigatória.',
    data: 'Informe uma data de pagamento válida.',
    futura: 'A data do pagamento não pode estar no futuro.',
  },
  formaPagamento: { required: 'Selecione a forma de pagamento.' },
  clienteId: { required: 'Selecione a cliente.' },
  agendamentoId: { required: 'Selecione o agendamento.' },
};

@Component({
  selector: 'app-lancamento-form',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './lancamento-form.html',
  styleUrl: './lancamento-form.scss',
})
export class LancamentoForm implements OnInit {
  private readonly service = inject(LancamentoService);
  private readonly clienteService = inject(ClienteService);
  private readonly agendamentoService = inject(AgendamentoService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private id: number | null = null;
  private redirecionando = false;
  /** Idempotency-Key of the PAGO creation in progress; reused while the request is unchanged. */
  private readonly chave = new ChaveIdempotente();

  /** When set, the form is embedded to receive payment for this completed appointment. */
  readonly agendamento = input<Agendamento | null>(null);
  readonly salvo = output<Lancamento>();
  readonly fechar = output<void>();

  /** Net amount already received for the embedded appointment; null until the API answers. */
  protected readonly recebido = signal<number | null>(null);
  protected readonly saldoErro = signal<string | null>(null);
  private readonly valorInformado = signal<number | null>(null);

  protected readonly saldo = computed(() => {
    const agendamento = this.agendamento();
    const recebido = this.recebido();
    if (!agendamento || recebido === null) return null;
    return saldoRestante(agendamento.precoTotal, recebido);
  });
  protected readonly valorDesteRecebimento = computed(() => {
    const v = this.valorInformado();
    return typeof v === 'number' && Number.isFinite(v) && v > 0 ? v : 0;
  });
  protected readonly saldoApos = computed(
    () => (emCentavos(this.saldo() ?? 0) - emCentavos(this.valorDesteRecebimento())) / 100,
  );

  protected readonly formas = FORMAS_PAGAMENTO.map((f) => ({ valor: f, rotulo: FORMA_ROTULOS[f] }));
  protected readonly tipoRotulos = TIPO_ROTULOS;
  protected readonly formatarMoeda = formatarMoeda;
  protected readonly hoje = hojeSP();

  protected readonly form = new FormGroup({
    tipo: new FormControl<'RECEITA' | 'DESPESA'>('RECEITA', { nonNullable: true }),
    status: new FormControl<'PENDENTE' | 'PAGO'>('PENDENTE', { nonNullable: true }),
    descricao: new FormControl('', { nonNullable: true }),
    valor: new FormControl<number | null>(null),
    categoriaId: new FormControl('', { nonNullable: true }),
    observacoes: new FormControl('', { nonNullable: true }),
    dataVencimento: new FormControl('', { nonNullable: true }),
    dataPagamento: new FormControl(hojeSP(), { nonNullable: true }),
    formaPagamento: new FormControl('', { nonNullable: true }),
    vinculo: new FormControl<Vinculo>('NENHUM', { nonNullable: true }),
    clienteId: new FormControl('', { nonNullable: true }),
    agendamentoId: new FormControl('', { nonNullable: true }),
  });

  protected readonly editando = signal(false);
  protected readonly lancamento = signal<Lancamento | null>(null);
  protected readonly loading = signal(false);
  protected readonly loadError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  protected readonly tipo = signal<'RECEITA' | 'DESPESA'>('RECEITA');
  protected readonly status = signal<'PENDENTE' | 'PAGO'>('PENDENTE');
  protected readonly vinculo = signal<Vinculo>('NENHUM');

  private readonly categorias = signal<CategoriaFinanceira[]>([]);
  protected readonly categoriasErro = signal<string | null>(null);
  protected readonly clientes = signal<Cliente[]>([]);
  protected readonly agendamentos = signal<Agendamento[]>([]);
  protected readonly referenciasErro = signal<string | null>(null);

  /** Only active categories of the entry's type. */
  protected readonly categoriasDoTipo = computed(() =>
    this.categorias().filter((c) => c.ativa && c.tipo === this.tipo()),
  );
  /** Cancelled appointments cannot receive revenue. */
  protected readonly agendamentosDisponiveis = computed(() =>
    this.agendamentos().filter((a) => a.status !== 'CANCELADO'),
  );
  protected readonly mostraVinculo = computed(
    () => !this.editando() && !this.agendamento() && this.tipo() === 'RECEITA',
  );
  /** In edit mode the customer can only change on revenues without an appointment. */
  protected readonly mostraClienteNaEdicao = computed(() => {
    const l = this.lancamento();
    return this.editando() && !!l && l.tipo === 'RECEITA' && l.agendamentoId === null;
  });
  protected readonly bloqueado = computed(() => {
    const l = this.lancamento();
    return this.editando() && !!l && !ehPendente(l.status);
  });

  constructor() {
    const reagir = () => {
      this.tipo.set(this.form.controls.tipo.value);
      this.status.set(this.form.controls.status.value);
      this.vinculo.set(this.form.controls.vinculo.value);
      this.ajustarValidadores();
    };
    this.form.controls.tipo.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      // Category and links depend on the type
      this.form.patchValue({ categoriaId: '', vinculo: 'NENHUM', clienteId: '', agendamentoId: '' });
      reagir();
    });
    this.form.controls.status.valueChanges.pipe(takeUntilDestroyed()).subscribe(reagir);
    this.form.controls.valor.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((v) => this.valorInformado.set(v));
    this.form.controls.vinculo.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.form.patchValue({ clienteId: '', agendamentoId: '' });
      reagir();
    });
    this.ajustarValidadores();
  }

  ngOnInit(): void {
    const agendamento = this.agendamento();
    if (agendamento) {
      this.prepararRecebimento(agendamento);
      return;
    }
    const param = this.route.snapshot.paramMap.get('id');
    if (param !== null) {
      this.id = Number(param);
      this.editando.set(true);
      this.ajustarValidadores();
    }
    this.carregarCategorias();
    if (this.editando()) {
      this.carregar();
    } else {
      this.carregarClientesEAgendamentos();
    }
  }

  private prepararRecebimento(agendamento: Agendamento): void {
    this.form.patchValue({ tipo: 'RECEITA', status: 'PAGO' });
    this.form.patchValue({ vinculo: 'AGENDAMENTO' });
    this.form.patchValue({
      agendamentoId: String(agendamento.id),
      descricao: agendamento.servicos.map((s) => s.nome).join(', ').slice(0, 150),
    });
    this.carregarCategorias();
    this.carregarSaldo();
  }

  /** The balance comes from the unpaginated list of paid revenues, net of their refunds. */
  protected carregarSaldo(): void {
    const agendamento = this.agendamento();
    if (!agendamento) return;
    this.saldoErro.set(null);
    this.agendamentoService
      .receitasEstornaveis(agendamento.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (receitas) => {
          const primeiraVez = this.recebido() === null;
          this.recebido.set(recebidoLiquido(receitas));
          this.ajustarValidadores();
          // Only the first answer prefills: later refreshes keep what the user typed
          if (primeiraVez) this.form.controls.valor.setValue(this.saldo() || null);
        },
        error: (error: unknown) => {
          this.saldoErro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected get voltar(): string[] {
    return this.id === null
      ? ['/financeiro/lancamentos']
      : ['/financeiro/lancamentos', String(this.id)];
  }

  protected carregar(): void {
    if (this.id === null) return;
    this.loading.set(true);
    this.loadError.set(null);
    this.service
      .buscar(this.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (l) => {
          this.lancamento.set(l);
          if (l.tipo === 'ESTORNO') return;
          this.tipo.set(l.tipo);
          this.form.patchValue(
            {
              tipo: l.tipo,
              descricao: l.descricao,
              valor: l.valor,
              observacoes: l.observacoes ?? '',
              dataVencimento: l.dataVencimento ?? '',
              clienteId: l.clienteId === null ? '' : String(l.clienteId),
            },
            { emitEvent: false },
          );
          this.selecionarCategoriaAtual();
          if (l.tipo === 'RECEITA' && l.agendamentoId === null && ehPendente(l.status)) {
            this.carregarClientes();
          }
        },
        error: (error: unknown) => {
          this.loadError.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected carregarCategorias(): void {
    this.categoriasErro.set(null);
    this.service
      .categorias()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => {
          this.categorias.set(c);
          this.selecionarCategoriaAtual();
          this.sugerirCategoriaDeServicos();
        },
        error: (error: unknown) => {
          this.categoriasErro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  /** Suggests the default services category; the user can still pick another one. */
  private sugerirCategoriaDeServicos(): void {
    if (!this.agendamento() || this.form.controls.categoriaId.value) return;
    const servicos = this.categoriasDoTipo().find((c) => c.nome === 'Serviços');
    if (servicos) this.form.controls.categoriaId.setValue(String(servicos.id));
  }

  private selecionarCategoriaAtual(): void {
    const l = this.lancamento();
    if (!l || this.form.controls.categoriaId.value) return;
    // An inactive category is not accepted by the backend: the user has to pick another one
    if (this.categoriasDoTipo().some((c) => c.id === l.categoriaId)) {
      this.form.controls.categoriaId.setValue(String(l.categoriaId), { emitEvent: false });
    }
  }

  private carregarClientesEAgendamentos(): void {
    this.carregarClientes();
    const hoje = hojeSP();
    this.agendamentoService
      .listarPorPeriodo(
        paraIsoSP(somarDias(hoje, -JANELA_AGENDAMENTOS_DIAS), '00:00'),
        paraIsoSP(somarDias(hoje, JANELA_AGENDAMENTOS_DIAS + 1), '00:00'),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (a) => this.agendamentos.set(a),
        error: () => this.referenciasErro.set('Não foi possível carregar os agendamentos.'),
      });
  }

  private carregarClientes(): void {
    this.clienteService
      .listar()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => this.clientes.set(c),
        error: () => this.referenciasErro.set('Não foi possível carregar as clientes.'),
      });
  }

  protected rotuloAgendamento(a: Agendamento): string {
    return `${formatarDataHoraSP(a.dataHoraInicio)} · ${a.clienteNome} · ${formatarMoeda(a.precoTotal)}`;
  }

  /** Validators depend on the entry type, status and link; recomputed whenever those change. */
  private ajustarValidadores(): void {
    const c = this.form.controls;
    const editando = this.editando();
    const pendente = editando || this.status() === 'PENDENTE';
    const pago = !editando && this.status() === 'PAGO';
    const vinculo = this.vinculo();
    const definir = (control: AbstractControl, validadores: ValidatorFn[]) => {
      control.setValidators(validadores);
      control.updateValueAndValidity({ emitEvent: false });
    };

    definir(c.descricao, [Validators.required, nomeNaoVazio, Validators.maxLength(150)]);
    const acimaDoSaldo: ValidatorFn = (control) => {
      const saldo = this.saldo();
      return saldo !== null && typeof control.value === 'number' &&
        emCentavos(control.value) > emCentavos(saldo)
        ? { saldo: true }
        : null;
    };
    definir(c.valor, [Validators.required, valorValido, acimaDoSaldo]);
    definir(c.categoriaId, [Validators.required]);
    definir(c.observacoes, [Validators.maxLength(1000)]);
    definir(c.dataVencimento, pendente ? [Validators.required, dataValida] : [dataValida]);
    definir(c.dataPagamento, pago ? [Validators.required, dataValida, naoFutura] : []);
    definir(c.formaPagamento, pago ? [Validators.required] : []);
    definir(c.clienteId, !editando && vinculo === 'CLIENTE' ? [Validators.required] : []);
    definir(c.agendamentoId, !editando && vinculo === 'AGENDAMENTO' ? [Validators.required] : []);
  }

  protected mostrarErro(campo: Campo): boolean {
    const control = this.form.controls[campo];
    return control.invalid && (control.touched || this.submitted());
  }

  protected erroDe(campo: Campo): string {
    const erros = this.form.controls[campo].errors ?? {};
    if (typeof erros['server'] === 'string') return erros['server'];
    const chave = Object.keys(erros).find((k) => MENSAGENS[campo][k]);
    return chave ? MENSAGENS[campo][chave] : '';
  }

  protected enviar(): void {
    if (this.saving()) return;
    this.submitted.set(true);
    this.errorMessage.set(null);
    this.form.markAllAsTouched();
    if (this.form.invalid) return;
    // Never submit a receipt before the current balance is known
    if (this.agendamento() && !this.saldo()) return;

    this.saving.set(true);
    const salvar = this.editando() ? this.salvarEdicao() : this.salvarCriacao();
    salvar
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: (l) => {
          const agendamento = this.agendamento();
          if (agendamento) {
            this.service.concluirChave(this.escopoRecebimento(agendamento));
            this.salvo.emit(l);
            return;
          }
          this.chave.concluir();
          void this.router.navigate(['/financeiro/lancamentos', l.id], {
            state: {
              mensagem: this.editando()
                ? 'Lançamento atualizado com sucesso.'
                : 'Lançamento criado com sucesso.',
            },
          });
        },
        error: (error: unknown) => this.tratarErro(error),
      });
  }

  /** Builds the request exactly as the backend expects; fields that do not apply are not sent. */
  protected montarRequisicao(): LancamentoRequest {
    const v = this.form.getRawValue();
    const dados: LancamentoRequest = {
      tipo: v.tipo,
      status: v.status,
      categoriaId: Number(v.categoriaId),
      descricao: v.descricao.trim(),
      valor: v.valor as number,
    };
    const observacoes = v.observacoes.trim();
    if (observacoes) dados.observacoes = observacoes;
    if (v.dataVencimento) dados.dataVencimento = v.dataVencimento;
    // Pending entries do not accept payment data: it is only sent for PAGO
    if (v.status === 'PAGO') {
      dados.dataPagamento = v.dataPagamento;
      dados.formaPagamento = v.formaPagamento as FormaPagamento;
    }
    if (v.tipo === 'RECEITA') {
      if (v.vinculo === 'CLIENTE') dados.clienteId = Number(v.clienteId);
      if (v.vinculo === 'AGENDAMENTO') dados.agendamentoId = Number(v.agendamentoId);
    }
    return dados;
  }

  private salvarCriacao() {
    const dados = this.montarRequisicao();
    // Only PAGO creations carry an Idempotency-Key
    const agendamento = this.agendamento();
    // Embedded receipts keep the key in the service, so closing and reopening still reuses it
    const idempotente = agendamento
      ? this.service.chaveDe(this.escopoRecebimento(agendamento))
      : this.chave;
    const chave = dados.status === 'PAGO' ? idempotente.obter(JSON.stringify(dados)) : undefined;
    return this.service.criar(dados, chave);
  }

  private escopoRecebimento(agendamento: Agendamento): string {
    return `recebimento:${agendamento.id}`;
  }

  private salvarEdicao() {
    const v = this.form.getRawValue();
    const dados: LancamentoEdicaoRequest = {
      descricao: v.descricao.trim(),
      valor: v.valor as number,
      dataVencimento: v.dataVencimento,
      categoriaId: Number(v.categoriaId),
      observacoes: v.observacoes.trim() || null,
      clienteId: this.mostraClienteNaEdicao() && v.clienteId ? Number(v.clienteId) : null,
    };
    return this.service.atualizar(this.id as number, dados);
  }

  private tratarErro(error: unknown): void {
    this.errorMessage.set(mensagemDeErroLancamento(error, 'salvar'));
    this.tratarSessaoExpirada(error);
    // A conflict may mean the balance changed elsewhere
    if (error instanceof HttpErrorResponse && error.status === 409) this.carregarSaldo();
    const campos: unknown = error instanceof HttpErrorResponse ? error.error?.errors : null;
    if (!Array.isArray(campos)) return;
    for (const campo of campos) {
      if (typeof campo?.field !== 'string' || typeof campo?.message !== 'string') continue;
      const control = this.form.get(campo.field);
      if (control) {
        control.setErrors({ ...control.errors, server: campo.message });
        control.markAsTouched();
      }
    }
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
