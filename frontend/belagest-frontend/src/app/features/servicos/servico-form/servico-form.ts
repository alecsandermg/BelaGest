import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { ServicoRequest } from '../servico.model';
import { mensagemDeErro, ServicoService } from '../servico.service';

type Campo = 'nome' | 'descricao' | 'preco' | 'duracaoMinutos';

export function nomeNaoVazio(control: AbstractControl): ValidationErrors | null {
  return typeof control.value === 'string' && control.value.length > 0 && !control.value.trim()
    ? { required: true }
    : null;
}

export function precoValido(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (value === null) return null;
  return typeof value === 'number' &&
    Number.isFinite(value) &&
    value > 0 &&
    value <= 99999999.99 &&
    /^\d+(\.\d{1,2})?$/.test(String(value))
    ? null
    : { preco: true };
}

export function duracaoValida(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (value === null) return null;
  return typeof value === 'number' && Number.isInteger(value) && value > 0 && value <= 2147483647
    ? null
    : { duracao: true };
}

const MENSAGENS: Record<string, Record<string, string>> = {
  nome: {
    required: 'O nome é obrigatório.',
    maxlength: 'O nome deve ter no máximo 120 caracteres.',
  },
  preco: {
    required: 'O preço é obrigatório.',
    preco: 'Informe um preço maior que zero, com até 8 dígitos inteiros e 2 casas decimais.',
  },
  duracaoMinutos: {
    required: 'A duração é obrigatória.',
    duracao: 'Informe uma duração inteira em minutos, maior que zero e de no máximo 2147483647.',
  },
};

@Component({
  selector: 'app-servico-form',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './servico-form.html',
  styleUrl: '../servicos.scss',
})
export class ServicoForm implements OnInit {
  private readonly service = inject(ServicoService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private id: number | null = null;

  protected readonly form = new FormGroup({
    nome: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, nomeNaoVazio, Validators.maxLength(120)],
    }),
    descricao: new FormControl('', { nonNullable: true }),
    preco: new FormControl<number | null>(null, [Validators.required, precoValido]),
    duracaoMinutos: new FormControl<number | null>(null, [Validators.required, duracaoValida]),
  });
  protected readonly editing = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  ngOnInit(): void {
    const param = this.route.snapshot.paramMap.get('id');
    if (param !== null) {
      this.id = Number(param);
      this.editing.set(true);
      this.load();
    }
  }

  protected get backLink(): string[] {
    return this.id === null ? ['/servicos'] : ['/servicos', String(this.id)];
  }

  protected load(): void {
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
        next: (servico) =>
          this.form.reset({
            nome: servico.nome,
            descricao: servico.descricao ?? '',
            preco: servico.preco,
            duracaoMinutos: servico.duracaoMinutos,
          }),
        error: (error: unknown) => this.loadError.set(mensagemDeErro(error, 'carregar')),
      });
  }

  protected showError(name: Campo): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || this.submitted());
  }

  protected errorFor(name: Campo): string {
    const errors = this.form.controls[name].errors ?? {};
    if (typeof errors['server'] === 'string') return errors['server'];
    const key = Object.keys(errors).find((k) => MENSAGENS[name]?.[k]);
    return key ? MENSAGENS[name][key] : '';
  }

  protected submit(): void {
    if (this.saving()) return;
    this.submitted.set(true);
    this.errorMessage.set(null);
    const v = this.form.getRawValue();
    if (this.form.invalid || v.preco === null || v.duracaoMinutos === null) return;
    const dados: ServicoRequest = {
      nome: v.nome.trim(),
      descricao: v.descricao.trim() || null,
      preco: v.preco,
      duracaoMinutos: v.duracaoMinutos,
    };
    this.saving.set(true);
    const request =
      this.id === null ? this.service.cadastrar(dados) : this.service.atualizar(this.id, dados);
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: (servico) => {
          void this.router.navigate(['/servicos', servico.id], {
            state: {
              mensagem: this.editing()
                ? 'Serviço atualizado com sucesso.'
                : 'Serviço cadastrado com sucesso.',
            },
          });
        },
        error: (error: unknown) => this.handleError(error),
      });
  }

  private handleError(error: unknown): void {
    this.errorMessage.set(mensagemDeErro(error, 'salvar'));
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
}
