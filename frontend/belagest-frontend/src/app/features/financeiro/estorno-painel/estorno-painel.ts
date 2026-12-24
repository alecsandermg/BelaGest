import { Component, computed, DestroyRef, inject, input, OnInit, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { finalize, Observable } from 'rxjs';
import { ehDataCivil, hojeSP } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { errosDeCampos } from '../financeiro-erros';
import { FormaPagamento, Lancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import { FORMA_ROTULOS, FORMAS_PAGAMENTO } from '../lancamento.model';
import { LancamentoService, mensagemDeErroLancamento } from '../lancamento.service';

export type ModoEstorno = 'estorno' | 'correcao';

const TEXTOS = {
  estorno: {
    titulo: 'Registrar estorno',
    confirmar: 'Confirmar estorno',
    emAndamento: 'Registrando estorno…',
    aviso:
      'O estorno é definitivo: depois de registrado ele não pode ser editado nem excluído. Se houver erro, ele só pode ser corrigido por uma nova receita compensatória.',
    valor: 'Valor do estorno (R$) *',
    data: 'Data da devolução *',
    forma: 'Forma de devolução *',
  },
  correcao: {
    titulo: 'Corrigir estorno',
    confirmar: 'Confirmar correção',
    emAndamento: 'Registrando correção…',
    aviso:
      'A correção cria uma nova receita paga (compensatória) com o mesmo valor do estorno. O estorno original é preservado e não é alterado.',
    valor: 'Valor da correção (R$)',
    data: 'Data do recebimento *',
    forma: 'Forma de recebimento *',
  },
} as const;

/**
 * Inline panel to register a refund of a paid revenue (`modo = 'estorno'`) or the correction of a
 * refund (`modo = 'correcao'`). Both require an Idempotency-Key, which stays the same while the
 * user retries the same request and changes when the data changes.
 */
@Component({
  selector: 'app-estorno-painel',
  imports: [ReactiveFormsModule],
  templateUrl: './estorno-painel.html',
  styleUrl: './estorno-painel.scss',
})
export class EstornoPainel implements OnInit {
  private readonly service = inject(LancamentoService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private redirecionando = false;

  readonly modo = input.required<ModoEstorno>();
  /** The paid revenue being refunded, or the refund being corrected. */
  readonly lancamento = input.required<Lancamento>();
  /** Refundable balance when known (estorno only); null when it could not be computed. */
  readonly restante = input<number | null>(null);
  /** Earliest accepted date: the original revenue's payment date. */
  readonly dataMinima = input<string | null>(null);
  /** Emits the created entry (refund or compensating revenue). */
  readonly registrado = output<Lancamento>();
  readonly fechar = output<void>();

  protected readonly textos = computed(() => TEXTOS[this.modo()]);
  protected readonly formas = FORMAS_PAGAMENTO.map((f) => ({ valor: f, rotulo: FORMA_ROTULOS[f] }));
  protected readonly formatarMoeda = formatarMoeda;
  protected readonly hoje = hojeSP();
  protected readonly form = new FormGroup({
    valor: new FormControl<number | null>(null),
    dataPagamento: new FormControl(hojeSP(), { nonNullable: true }),
    formaPagamento: new FormControl('', { nonNullable: true }),
  });
  protected readonly processando = signal(false);
  protected readonly erroForm = signal<string | null>(null);
  protected readonly erroApi = signal<string | null>(null);

  ngOnInit(): void {
    // Inputs are only available from here on: the refund defaults to the whole refundable balance
    const l = this.lancamento();
    const inicial = this.modo() === 'correcao' ? l.valor : (this.restante() ?? l.valor);
    this.form.controls.valor.setValue(inicial);
  }

  protected confirmar(): void {
    if (this.processando()) return;
    this.erroApi.set(null);
    const l = this.lancamento();
    const modo = this.modo();
    const v = this.form.getRawValue();
    const valor = modo === 'correcao' ? l.valor : v.valor;

    const erro = this.validar(valor, v.dataPagamento, v.formaPagamento);
    this.erroForm.set(erro);
    if (erro || valor === null) return;

    const escopo = `${modo}:${l.id}`;
    const chave = this.service.chaveDe(escopo).obter(`${valor}|${v.dataPagamento}|${v.formaPagamento}`);
    const forma = v.formaPagamento as FormaPagamento;
    const requisicao: Observable<Lancamento> =
      modo === 'estorno'
        ? this.service.estornar(
            l.id,
            { valorEstorno: valor, dataPagamentoEstorno: v.dataPagamento, formaPagamentoEstorno: forma },
            chave,
          )
        : this.service.corrigir(
            l.id,
            { valorCorrecao: valor, dataPagamentoCorrecao: v.dataPagamento, formaPagamentoCorrecao: forma },
            chave,
          );
    this.processando.set(true);
    requisicao
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processando.set(false)),
      )
      .subscribe({
        next: (criado) => {
          this.service.concluirChave(escopo);
          this.registrado.emit(criado);
        },
        error: (error: unknown) => {
          // The panel stays open with the data the user typed
          const campos = errosDeCampos(error).map((e) => e.message);
          this.erroApi.set(
            campos.length > 0 ? campos.join(' ') : mensagemDeErroLancamento(error, 'salvar'),
          );
          if (naoAutorizado(error) && !this.redirecionando) {
            this.redirecionando = true;
            void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
          }
        },
      });
  }

  private validar(valor: number | null, data: string, forma: string): string | null {
    const rotuloValor = this.modo() === 'estorno' ? 'do estorno' : 'da correção';
    if (valor === null || !Number.isFinite(valor) || valor <= 0)
      return `O valor ${rotuloValor} deve ser maior que zero.`;
    if (!/^\d+(\.\d{1,2})?$/.test(String(valor)) || valor >= 100000000)
      return `O valor ${rotuloValor} deve ter no máximo 8 dígitos inteiros e 2 casas decimais.`;
    const restante = this.restante();
    if (this.modo() === 'estorno' && restante !== null && valor > restante)
      return `O valor do estorno não pode exceder o saldo estornável de ${formatarMoeda(restante)}.`;
    if (!ehDataCivil(data)) return 'Informe a data.';
    if (data > hojeSP()) return 'A data não pode estar no futuro.';
    const minima = this.dataMinima();
    if (this.modo() === 'estorno' && minima && data < minima)
      return 'A data do estorno não pode ser anterior à data do pagamento da receita.';
    if (!forma) return 'Selecione a forma de pagamento.';
    return null;
  }
}
