import { HttpErrorResponse } from '@angular/common/http';
import { Location } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';

const DEFAULT_URL = '/dashboard';

const MESSAGES = {
  invalidData: 'Verifique os dados informados e tente novamente.',
  invalidCredentials: 'E-mail ou senha inválidos.',
  unavailable: 'Login temporariamente indisponível. Tente novamente em instantes.',
};

const MAX_PASSWORD_BYTES = 72;

/** BCrypt limit, counted in UTF-8 bytes rather than string characters. */
export function maxUtf8Bytes(max: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    const bytes = typeof value === 'string' ? new TextEncoder().encode(value).length : 0;
    return bytes > max ? { maxUtf8Bytes: { max, actual: bytes } } : null;
  };
}

/** Accepts only internal absolute paths, rejecting scheme-relative and backslash tricks. */
export function safeReturnUrl(value: string | null): string {
  if (!value || !/^\/(?![/\\])/.test(value) || /[\\\u0000-\u001f]/.test(value)) {
    return DEFAULT_URL;
  }
  return value;
}

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './login.html',
  styleUrl: './login.scss',
})
export class Login {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly contaCriada = !!(
    inject(Location).getState() as { contaCriada?: boolean } | null
  )?.contaCriada;

  protected readonly form = new FormGroup({
    email: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.email, Validators.maxLength(150)],
    }),
    senha: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, maxUtf8Bytes(MAX_PASSWORD_BYTES)],
    }),
  });

  protected readonly loading = signal(false);
  protected readonly submitted = signal(false);
  protected readonly showPassword = signal(false);
  protected readonly errorMessage = signal<string | null>(null);

  protected showError(name: 'email' | 'senha'): boolean {
    const control = this.form.controls[name];
    return control.invalid && (control.touched || this.submitted());
  }

  protected togglePassword(): void {
    this.showPassword.update((visible) => !visible);
  }

  protected submit(): void {
    if (this.loading()) {
      return;
    }

    this.submitted.set(true);
    this.errorMessage.set(null);

    if (this.form.invalid) {
      return;
    }

    this.loading.set(true);
    this.auth
      .login(this.form.getRawValue())
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: () =>
          this.router.navigateByUrl(
            safeReturnUrl(this.route.snapshot.queryParamMap.get('returnUrl')),
          ),
        error: (error: unknown) => this.errorMessage.set(this.messageFor(error)),
      });
  }

  private messageFor(error: unknown): string {
    const status = error instanceof HttpErrorResponse ? error.status : 0;

    if (status === 400) {
      return MESSAGES.invalidData;
    }
    if (status === 401) {
      return MESSAGES.invalidCredentials;
    }
    return MESSAGES.unavailable;
  }
}
