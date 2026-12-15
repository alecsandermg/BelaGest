import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, forkJoin, of } from 'rxjs';
import { Cliente } from '../../clientes/cliente.model';
import { ClienteService } from '../../clientes/cliente.service';
import { ServicoService } from '../../servicos/servico.service';
import {
  dataCivilSP,
  ehDataCivil,
  foraDoHorarioComercial,
  horaSP,
  paraIsoSP,
} from '../agendamento-datas';
import { Agendamento, formatarPreco, podeEditar } from '../agendamento.model';
import { AgendamentoService, mensagemDeErro, naoAutorizado } from '../agendamento.service';

type Campo = 'clienteId' | 'data' | 'hora' | 'observacoes';

interface OpcaoServico {
  id: number;
  nome: string;
  preco: number;
  duracao: number;
  inativo: boolean;
}

const MENSAGENS: Record<string, string> = {
  clienteId: 'Selecione a cliente.',
  data: 'Informe a data do agendamento.',
  hora: 'Informe o horário de início.',
};

// Backend field names mapped to the form controls that display them.
const CAMPOS_DA_API: Record<string, Campo> = {
  clienteId: 'clienteId',
  dataHoraInicio: 'data',
  observacoes: 'observacoes',
};

@Component({
  selector: 'app-agendamento-form',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './agendamento-form.html',
  styleUrls: ['../agendamentos.scss', './agendamento-form.scss'],
})
export class AgendamentoForm implements OnInit {
  private readonly service = inject(AgendamentoService);
  private readonly clienteService = inject(ClienteService);
  private readonly servicoService = inject(ServicoService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private id: number | null = null;

  protected readonly formatarPreco = formatarPreco;

  protected readonly form = new FormGroup({
    clienteId: new FormControl<number | null>(null, [Validators.required]),
    data: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    hora: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    observacoes: new FormControl('', { nonNullable: true }),
  });

  protected readonly editing = signal(false);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly naoEditavel = signal(false);
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly servicosError = signal<string | null>(null);

  protected readonly clientes = signal<Cliente[]>([]);
  protected readonly opcoes = signal<OpcaoServico[]>([]);
  protected readonly selecionados = signal<number[]>([]);
  private readonly valores = signal(this.form.getRawValue());

  protected readonly escolhidos = computed(() => {
    const ids = new Set(this.selecionados());
    return this.opcoes().filter((opcao) => ids.has(opcao.id));
  });
  // Estimate only: the backend recalculates and remains authoritative.
  protected readonly precoTotal = computed(
    () => Math.round(this.escolhidos().reduce((soma, o) => soma + o.preco, 0) * 100) / 100,
  );
  protected readonly duracaoTotal = computed(() =>
    this.escolhidos().reduce((soma, o) => soma + o.duracao, 0),
  );
  protected readonly fimPrevisto = computed(() => {
    const { data, hora } = this.valores();
    if (!ehDataCivil(data) || !hora || this.duracaoTotal() === 0) return null;
    const fim = new Date(Date.parse(paraIsoSP(data, hora)) + this.duracaoTotal() * 60_000);
    return horaSP(fim);
  });
  protected readonly foraDoHorario = computed(() => {
    const { hora } = this.valores();
    return !!hora && this.duracaoTotal() > 0 && foraDoHorarioComercial(hora, this.duracaoTotal());
  });

  constructor() {
    this.form.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.valores.set(this.form.getRawValue()));
  }

  ngOnInit(): void {
    const param = this.route.snapshot.paramMap.get('id');
    if (param !== null) {
      this.id = Number(param);
      this.editing.set(true);
    } else {
      const data = this.route.snapshot.queryParamMap.get('data');
      if (ehDataCivil(data)) this.form.patchValue({ data });
    }
    this.load();
  }

  protected get backLink(): string[] {
    return ['/agendamentos'];
  }

  protected get backQuery(): Record<string, string> {
    const { data } = this.valores();
    return ehDataCivil(data) ? { data } : {};
  }

  protected load(): void {
    this.loading.set(true);
    this.loadError.set(null);
    forkJoin({
      clientes: this.clienteService.listar(),
      servicos: this.servicoService.listar(false),
      agendamento: this.id === null ? of(null) : this.service.buscar(this.id),
    })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: ({ clientes, servicos, agendamento }) => {
          this.clientes.set([...clientes].sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR')));
          const ativas: OpcaoServico[] = servicos
            .filter((s) => s.ativo)
            .map((s) => ({
              id: s.id,
              nome: s.nome,
              preco: s.preco,
              duracao: s.duracaoMinutos,
              inativo: false,
            }));
          this.opcoes.set(ativas);
          if (agendamento) this.preencher(agendamento);
        },
        error: (error: unknown) => {
          this.loadError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private preencher(agendamento: Agendamento): void {
    if (!podeEditar(agendamento.status)) {
      this.naoEditavel.set(true);
      return;
    }
    // Services already in the appointment stay selectable even if they were deactivated since.
    const conhecidos = new Set(this.opcoes().map((o) => o.id));
    const mantidos: OpcaoServico[] = agendamento.servicos
      .filter((s) => !conhecidos.has(s.servicoId))
      .map((s) => ({
        id: s.servicoId,
        nome: s.nome,
        preco: s.precoAplicado,
        duracao: s.duracaoAplicada,
        inativo: true,
      }));
    this.opcoes.update((lista) => [...lista, ...mantidos]);
    this.selecionados.set(agendamento.servicos.map((s) => s.servicoId));
    this.form.reset({
      clienteId: agendamento.clienteId,
      data: dataCivilSP(agendamento.dataHoraInicio),
      hora: horaSP(agendamento.dataHoraInicio),
      observacoes: agendamento.observacoes ?? '',
    });
  }

  protected estaSelecionado(id: number): boolean {
    return this.selecionados().includes(id);
  }

  protected alternarServico(id: number): void {
    this.servicosError.set(null);
    this.selecionados.update((lista) =>
      lista.includes(id) ? lista.filter((item) => item !== id) : [...lista, id],
    );
  }

  protected showError(name: Campo): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || this.submitted());
  }

  protected errorFor(name: Campo): string {
    const errors = this.form.controls[name].errors ?? {};
    if (typeof errors['server'] === 'string') return errors['server'];
    return errors['required'] ? (MENSAGENS[name] ?? '') : '';
  }

  protected get semServicosSelecionados(): boolean {
    return this.submitted() && this.selecionados().length === 0;
  }

  protected submit(): void {
    if (this.saving()) return;
    this.submitted.set(true);
    this.errorMessage.set(null);
    this.servicosError.set(null);

    const v = this.form.getRawValue();
    if (this.form.invalid || v.clienteId === null || this.selecionados().length === 0) {
      this.form.markAllAsTouched();
      return;
    }

    const dados = {
      clienteId: v.clienteId,
      dataHoraInicio: paraIsoSP(v.data, v.hora),
      // Keep the order shown in the list rather than the click order.
      servicoIds: this.opcoes()
        .filter((o) => this.selecionados().includes(o.id))
        .map((o) => o.id),
      observacoes: v.observacoes.trim() || null,
    };

    this.saving.set(true);
    const request =
      this.id === null ? this.service.criar(dados) : this.service.atualizar(this.id, dados);
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: (agendamento) => {
          void this.router.navigate(['/agendamentos'], {
            queryParams: { data: dataCivilSP(agendamento.dataHoraInicio) },
            state: {
              mensagem: this.editing()
                ? 'Agendamento atualizado com sucesso.'
                : 'Agendamento criado com sucesso.',
            },
          });
        },
        error: (error: unknown) => this.handleError(error),
      });
  }

  private handleError(error: unknown): void {
    this.errorMessage.set(mensagemDeErro(error, 'salvar'));
    if (this.tratarSessaoExpirada(error)) return;
    const campos: unknown = error instanceof HttpErrorResponse ? error.error?.errors : null;
    if (!Array.isArray(campos)) return;
    for (const campo of campos) {
      if (typeof campo?.field !== 'string' || typeof campo?.message !== 'string') continue;
      if (campo.field === 'servicoIds') {
        this.servicosError.set(campo.message);
        continue;
      }
      const nome = CAMPOS_DA_API[campo.field];
      const control = nome ? this.form.controls[nome] : null;
      if (control) {
        control.setErrors({ ...control.errors, server: campo.message });
        control.markAsTouched();
      }
    }
  }

  private tratarSessaoExpirada(error: unknown): boolean {
    if (!naoAutorizado(error)) return false;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
    return true;
  }
}
