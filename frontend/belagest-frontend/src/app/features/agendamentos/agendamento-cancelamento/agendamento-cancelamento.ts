import { Component, computed, DestroyRef, inject, input, OnInit, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { ehDataCivil, formatarDataCivil, hojeSP } from '../agendamento-datas';
import {
  AgendamentoCancelamentoRequest,
  AgendamentoCancelamentoResponse,
  EstornoCancelamentoRequest,
  FormaEstorno,
  ReceitaEstornavel,
} from '../agendamento-cancelamento.model';
import { Agendamento, formatarPreco } from '../agendamento.model';
import { AgendamentoService, mensagemDeErro, naoAutorizado } from '../agendamento.service';
import { errosDeCampos } from '../../financeiro/financeiro-erros';
import { FORMA_ROTULOS, FORMAS_PAGAMENTO } from '../../financeiro/lancamento.model';

interface LinhaEstorno {
  receita: ReceitaEstornavel;
  form: FormGroup<{
    valor: FormControl<number | null>;
    data: FormControl<string>;
    forma: FormControl<string>;
  }>;
}

const centavos = (valor: number): number => Math.round(valor * 100);

/**
 * Cancellation of an appointment together with the refunds of what was received, through the
 * atomic backend endpoint (refunds, pending revenues, appointment and history in one transaction).
 * Nothing is registered before the user confirms; on errors the panel keeps everything typed.
 */
@Component({
  selector: 'app-agendamento-cancelamento',
  imports: [ReactiveFormsModule],
  templateUrl: './agendamento-cancelamento.html',
  styleUrl: './agendamento-cancelamento.scss',
})
export class AgendamentoCancelamento implements OnInit {
  private readonly service = inject(AgendamentoService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private redirecionando = false;

  readonly agendamento = input.required<Agendamento>();
  readonly cancelado = output<AgendamentoCancelamentoResponse>();
  readonly fechar = output<void>();

  protected readonly formas = FORMAS_PAGAMENTO.map((f) => ({ valor: f, rotulo: FORMA_ROTULOS[f] }));
  protected readonly formaRotulos = FORMA_ROTULOS;
  protected readonly formatarMoeda = formatarPreco;
  protected readonly formatarData = formatarDataCivil;
  protected readonly hoje = hojeSP();

  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly linhas = signal<LinhaEstorno[]>([]);
  protected readonly motivo = new FormControl('', { nonNullable: true });
  protected readonly processando = signal(false);
  protected readonly erroForm = signal<string | null>(null);
  protected readonly erroApi = signal<string | null>(null);
  /** Bumped whenever a refund field changes, so the totals below recompute. */
  private readonly versao = signal(0);

  /** Rows that still have something to refund. */
  protected readonly comSaldo = computed(() =>
    this.linhas().filter((l) => centavos(l.receita.valorRestanteEstornavel) > 0),
  );
  protected readonly totalRecebido = computed(
    () =>
      this.linhas().reduce(
        (acc, l) => acc + centavos(l.receita.valorOriginal) - centavos(l.receita.valorJaEstornado),
        0,
      ) / 100,
  );
  /** What has to be refunded before the appointment can be cancelled. */
  protected readonly totalAEstornar = computed(
    () => this.linhas().reduce((acc, l) => acc + centavos(l.receita.valorRestanteEstornavel), 0) / 100,
  );
  protected readonly totalInformado = computed(() => {
    this.versao();
    return this.comSaldo().reduce((acc, l) => acc + centavos(this.valorDe(l)), 0) / 100;
  });
  protected readonly faltante = computed(
    () => (centavos(this.totalAEstornar()) - centavos(this.totalInformado())) / 100,
  );

  ngOnInit(): void {
    this.carregar();
  }

  protected carregar(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.service
      .receitasEstornaveis(this.agendamento().id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (receitas) => this.linhas.set(receitas.map((r) => this.criarLinha(r))),
        error: (error: unknown) => {
          this.loadError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private criarLinha(receita: ReceitaEstornavel): LinhaEstorno {
    const form = new FormGroup({
      // Default: refund everything that is still refundable, the same way it was received
      valor: new FormControl<number | null>(receita.valorRestanteEstornavel),
      data: new FormControl(hojeSP(), { nonNullable: true }),
      forma: new FormControl<string>(receita.formaPagamentoOriginal, { nonNullable: true }),
    });
    form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.versao.update((n) => n + 1));
    return { receita, form };
  }

  private valorDe(l: LinhaEstorno): number {
    const v = l.form.controls.valor.value;
    return typeof v === 'number' && Number.isFinite(v) && v > 0 ? v : 0;
  }

  protected confirmar(): void {
    if (this.processando()) return;
    this.erroApi.set(null);
    const erro = this.validar();
    this.erroForm.set(erro);
    if (erro) return;

    const dados: AgendamentoCancelamentoRequest = {};
    const motivo = this.motivo.value.trim();
    if (motivo) dados.motivo = motivo;
    const estornos: EstornoCancelamentoRequest[] = this.comSaldo()
      .filter((l) => this.valorDe(l) > 0)
      .map((l) => ({
        receitaId: l.receita.receitaId,
        valorEstorno: this.valorDe(l),
        dataPagamentoEstorno: l.form.controls.data.value,
        formaPagamentoEstorno: l.form.controls.forma.value as FormaEstorno,
      }));
    if (estornos.length > 0) dados.estornos = estornos;

    this.processando.set(true);
    this.service
      .cancelarComEstornos(this.agendamento().id, dados)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processando.set(false)),
      )
      .subscribe({
        next: (resposta) => this.cancelado.emit(resposta),
        error: (error: unknown) => {
          // Stays open with every typed value; field errors from the backend are listed
          const campos = errosDeCampos(error).map((e) => e.message);
          this.erroApi.set(campos.length > 0 ? campos.join(' ') : mensagemDeErro(error, 'cancelar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private validar(): string | null {
    if (this.motivo.value.trim().length > 500) return 'O motivo deve ter no máximo 500 caracteres.';
    for (const l of this.comSaldo()) {
      const nome = l.receita.descricao;
      const valor = l.form.controls.valor.value;
      if (valor === null || valor === undefined) continue;
      if (!Number.isFinite(valor) || valor < 0) return `Informe um valor válido para o estorno de “${nome}”.`;
      if (valor === 0) continue;
      if (!/^\d+(\.\d{1,2})?$/.test(String(valor)))
        return `O estorno de “${nome}” deve ter no máximo 2 casas decimais.`;
      if (centavos(valor) > centavos(l.receita.valorRestanteEstornavel))
        return `O estorno de “${nome}” não pode exceder o saldo estornável de ${formatarPreco(l.receita.valorRestanteEstornavel)}.`;
      const data = l.form.controls.data.value;
      if (!ehDataCivil(data)) return `Informe a data da devolução de “${nome}”.`;
      if (data > hojeSP()) return `A data da devolução de “${nome}” não pode estar no futuro.`;
      if (data < l.receita.dataPagamentoOriginal)
        return `A data da devolução de “${nome}” não pode ser anterior ao pagamento (${formatarDataCivil(l.receita.dataPagamentoOriginal)}).`;
      if (!l.form.controls.forma.value) return `Selecione a forma de devolução de “${nome}”.`;
    }
    if (centavos(this.faltante()) > 0)
      return `Ainda restam ${formatarPreco(this.faltante())} a estornar. O agendamento só pode ser cancelado quando o valor líquido recebido for zero.`;
    return null;
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
