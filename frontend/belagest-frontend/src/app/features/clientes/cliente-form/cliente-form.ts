import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, OnInit, signal } from '@angular/core';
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
import { Cliente, ClienteRequest } from '../cliente.model';
import { ClienteService, mensagemDeErro } from '../cliente.service';

type Campo = 'nome' | 'telefone' | 'email' | 'dataNascimento' | 'observacoes';

/** Backend uses @NotBlank, so whitespace-only values are rejected too. */
export function notBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  return typeof value === 'string' && value.length > 0 && value.trim().length === 0
    ? { required: true }
    : null;
}

const hoje = () => {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
};

/** Backend uses @Past: the date must be strictly before today (ISO strings compare lexically). */
export function pastDate(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  return typeof value === 'string' && value !== '' && value >= hoje() ? { past: true } : null;
}

const MENSAGENS: Record<string, Record<string, string>> = {
  nome: {
    required: 'O nome é obrigatório.',
    maxlength: 'O nome deve ter no máximo 120 caracteres.',
  },
  telefone: {
    required: 'O telefone é obrigatório.',
    maxlength: 'O telefone deve ter no máximo 20 caracteres.',
  },
  email: {
    email: 'Informe um e-mail válido.',
    maxlength: 'O e-mail deve ter no máximo 150 caracteres.',
  },
  dataNascimento: { past: 'A data de nascimento deve estar no passado.' },
};

@Component({
  selector: 'app-cliente-form',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './cliente-form.html',
  styleUrl: './cliente-form.scss',
})
export class ClienteForm implements OnInit {
  private readonly service = inject(ClienteService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = new FormGroup({
    nome: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, notBlank, Validators.maxLength(120)],
    }),
    telefone: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, notBlank, Validators.maxLength(20)],
    }),
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.email, Validators.maxLength(150)],
    }),
    dataNascimento: new FormControl('', { nonNullable: true, validators: [pastDate] }),
    observacoes: new FormControl('', { nonNullable: true }),
  });

  private id: number | null = null;
  protected readonly editing = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal<string | null>(null);
  protected readonly saving = signal(false);
  protected readonly submitted = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  ngOnInit(): void {
    const param = this.route.snapshot.paramMap.get('id');
    if (param === null) {
      return;
    }
    this.id = Number(param);
    this.editing.set(true);
    this.load();
  }

  protected get backLink(): string[] {
    return this.id === null ? ['/clientes'] : ['/clientes', String(this.id)];
  }

  protected load(): void {
    if (this.id === null) {
      return;
    }
    this.loading.set(true);
    this.loadError.set(null);
    this.service
      .buscar(this.id)
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (cliente: Cliente) =>
          this.form.reset({
            nome: cliente.nome,
            telefone: cliente.telefone,
            email: cliente.email ?? '',
            dataNascimento: cliente.dataNascimento ?? '',
            observacoes: cliente.observacoes ?? '',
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
    if (typeof errors['server'] === 'string') {
      return errors['server'];
    }
    const key = Object.keys(errors).find((k) => MENSAGENS[name]?.[k]);
    return key ? MENSAGENS[name][key] : '';
  }

  protected submit(): void {
    if (this.saving()) {
      return;
    }
    this.submitted.set(true);
    this.errorMessage.set(null);

    if (this.form.invalid) {
      return;
    }

    const v = this.form.getRawValue();
    const dados: ClienteRequest = {
      nome: v.nome.trim(),
      telefone: v.telefone.trim(),
      email: v.email.trim() || null,
      dataNascimento: v.dataNascimento || null,
      observacoes: v.observacoes.trim() || null,
    };

    this.saving.set(true);
    const request =
      this.id === null ? this.service.cadastrar(dados) : this.service.atualizar(this.id, dados);
    request.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: (cliente) => this.router.navigate(['/clientes', cliente.id]),
      error: (error: unknown) => this.handleError(error),
    });
  }

  private handleError(error: unknown): void {
    this.errorMessage.set(mensagemDeErro(error, 'salvar'));

    // Surface the backend's per-field messages next to the matching inputs.
    const campos = error instanceof HttpErrorResponse ? error.error?.errors : null;
    if (Array.isArray(campos)) {
      for (const { field, message } of campos) {
        const control = this.form.get(field);
        if (control && typeof message === 'string') {
          control.setErrors({ server: message });
          control.markAsTouched();
        }
      }
    }
  }
}
