import { Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { ehDataCivil, hojeSP } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { FormaPagamento, Lancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import { FORMA_ROTULOS, FORMAS_PAGAMENTO } from '../lancamento.model';
import { LancamentoService, mensagemDeErroLancamento } from '../lancamento.service';

/**
 * Inline panel that records the full payment of a pending entry. Shared by the transaction list
 * and the receivables/payables pages. The Idempotency-Key of the payment lives in
 * {@link LancamentoService}, so a retry of the same payment (same date and method) reuses it.
 */
@Component({
  selector: 'app-pagamento-painel',
  imports: [ReactiveFormsModule],
  templateUrl: './pagamento-painel.html',
  styleUrl: './pagamento-painel.scss',
})
export class PagamentoPainel {
  private readonly service = inject(LancamentoService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private redirecionando = false;

  readonly lancamento = input.required<Lancamento>();
  /** Emits the updated entry after the backend accepted the payment. */
  readonly pago = output<Lancamento>();
  readonly fechar = output<void>();

  protected readonly formas = FORMAS_PAGAMENTO.map((f) => ({ valor: f, rotulo: FORMA_ROTULOS[f] }));
  protected readonly formatarMoeda = formatarMoeda;
  protected readonly hoje = hojeSP();
  protected readonly form = new FormGroup({
    dataPagamento: new FormControl(hojeSP(), { nonNullable: true }),
    formaPagamento: new FormControl('', { nonNullable: true }),
  });
  protected readonly processando = signal(false);
  protected readonly erroForm = signal<string | null>(null);
  protected readonly erroApi = signal<string | null>(null);

  protected confirmar(): void {
    if (this.processando()) return;
    this.erroApi.set(null);
    const v = this.form.getRawValue();
    const erro = !ehDataCivil(v.dataPagamento)
      ? 'Informe a data do pagamento.'
      : v.dataPagamento > hojeSP()
        ? 'A data do pagamento não pode estar no futuro.'
        : !v.formaPagamento
          ? 'Selecione a forma de pagamento.'
          : null;
    this.erroForm.set(erro);
    if (erro) return;

    const l = this.lancamento();
    const chave = this.service.chaveDePagamento(l.id).obter(`${v.dataPagamento}|${v.formaPagamento}`);
    this.processando.set(true);
    this.service
      .pagar(
        l.id,
        { dataPagamento: v.dataPagamento, formaPagamento: v.formaPagamento as FormaPagamento },
        chave,
      )
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processando.set(false)),
      )
      .subscribe({
        next: (atualizado) => {
          this.service.concluirPagamento(l.id);
          this.pago.emit(atualizado);
        },
        error: (error: unknown) => {
          this.erroApi.set(mensagemDeErroLancamento(error, 'pagar'));
          if (naoAutorizado(error) && !this.redirecionando) {
            this.redirecionando = true;
            void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
          }
        },
      });
  }
}
