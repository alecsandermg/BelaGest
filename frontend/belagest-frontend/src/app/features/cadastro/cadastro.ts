import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { maxUtf8Bytes } from '../login/login';

type Campo = 'nome' | 'nomeNegocio' | 'email' | 'telefone' | 'senha' | 'confirmacao';

const MENSAGENS: Record<Campo, Record<string, string>> = {
  nome: {
    required: 'Informe seu nome completo.',
    maxlength: 'O nome deve ter no máximo 120 caracteres.',
  },
  nomeNegocio: { maxlength: 'O nome do negócio deve ter no máximo 150 caracteres.' },
  email: {
    required: 'Informe seu e-mail.',
    email: 'Informe um e-mail válido.',
    maxlength: 'O e-mail deve ter no máximo 150 caracteres.',
    duplicado: 'Este e-mail já está cadastrado.',
  },
  telefone: { telefone: 'Informe o telefone com DDD (10 ou 11 dígitos).' },
  senha: {
    required: 'Crie uma senha.',
    minlength: 'A senha deve ter no mínimo 8 caracteres.',
    maxUtf8Bytes:
      'A senha deve ter no máximo 72 bytes (caracteres acentuados e emojis ocupam mais de 1 byte).',
  },
  confirmacao: {
    required: 'Confirme sua senha.',
    diferente: 'As senhas não coincidem.',
  },
};

/** The API uses @NotBlank: whitespace alone does not count. */
function obrigatorio({ value }: AbstractControl): ValidationErrors | null {
  return String(value).trim() ? null : { required: true };
}

/** Optional; when filled, a Brazilian number with area code. */
function telefoneValido({ value }: AbstractControl): ValidationErrors | null {
  const texto = String(value).trim();
  if (!texto) return null;
  const digitos = texto.replace(/\D/g, '');
  return /^[\d\s()-]+$/.test(texto) && (digitos.length === 10 || digitos.length === 11)
    ? null
    : { telefone: true };
}

export function formatarTelefone(valor: string): string {
  if (telefoneValido({ value: valor } as AbstractControl)) return valor;
  return valor.replace(/\D/g, '').replace(/^(\d{2})(\d{4,5})(\d{4})$/, '($1) $2-$3');
}

const controle = (...validators: ((c: AbstractControl) => ValidationErrors | null)[]) =>
  new FormControl('', { nonNullable: true, validators });

@Component({
  selector: 'app-cadastro',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './cadastro.html',
  styleUrl: '../login/login.scss',
})
export class Cadastro {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly form = new FormGroup({
    nome: controle(obrigatorio, Validators.maxLength(120)),
    nomeNegocio: controle(Validators.maxLength(150)),
    email: controle(obrigatorio, Validators.email, Validators.maxLength(150)),
    telefone: controle(telefoneValido),
    senha: controle(obrigatorio, Validators.minLength(8), maxUtf8Bytes(72)),
    confirmacao: controle(Validators.required),
  });

  protected readonly loading = signal(false);
  protected readonly submitted = signal(false);
  protected readonly showPassword = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  protected erro(campo: Campo): string | null {
    const control = this.form.controls[campo];
    if (!control.touched && !this.submitted()) return null;

    // Compared here so it follows edits to either password field
    const { senha, confirmacao } = this.form.getRawValue();
    if (campo === 'confirmacao' && confirmacao && confirmacao !== senha) {
      return MENSAGENS.confirmacao['diferente'];
    }

    const [chave, valor] = Object.entries(control.errors ?? {})[0] ?? [];
    if (!chave) return null;
    return chave === 'servidor' ? (valor as string) : MENSAGENS[campo][chave];
  }

  protected formatar(): void {
    const { telefone } = this.form.controls;
    const formatado = formatarTelefone(telefone.value);
    if (formatado !== telefone.value) telefone.setValue(formatado);
  }

  /** Addresses pasted with surrounding spaces would fail the format check. */
  protected apararEmail(): void {
    const { email } = this.form.controls;
    if (email.value !== email.value.trim()) email.setValue(email.value.trim());
  }

  protected submit(): void {
    if (this.loading()) return;

    this.apararEmail();
    this.formatar();
    this.submitted.set(true);
    this.errorMessage.set(null);

    const v = this.form.getRawValue();
    if (this.form.invalid || v.senha !== v.confirmacao) return;

    this.loading.set(true);
    this.auth
      .cadastrar({
        nome: v.nome.trim(),
        email: v.email,
        senha: v.senha,
        telefone: v.telefone.trim() || null,
        nomeNegocio: v.nomeNegocio.trim() || null,
      })
      .subscribe({
        // Stays in the loading state until the screen is left
        next: () => void this.router.navigate(['/login'], { state: { contaCriada: true } }),
        error: (error: unknown) => {
          this.loading.set(false);
          this.tratar(error);
        },
      });
  }

  private tratar(error: unknown): void {
    const status = error instanceof HttpErrorResponse ? error.status : 0;

    if (status === 409) {
      this.form.controls.email.setErrors({ duplicado: true });
      this.errorMessage.set('Este e-mail já está cadastrado. Entre com ele ou use outro.');
      return;
    }
    if (status === 400) {
      const campos: { field: string; message: string }[] =
        (error as HttpErrorResponse).error?.errors ?? [];
      for (const { field, message } of campos) {
        this.form.get(field)?.setErrors({ servidor: message });
      }
      this.errorMessage.set('Verifique os dados informados e tente novamente.');
      return;
    }
    this.errorMessage.set('Cadastro temporariamente indisponível. Tente novamente em instantes.');
  }
}
