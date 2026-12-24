import { DatePipe, Location } from '@angular/common';
import { Component, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { AnamneseDetalhe, AnamneseResumo } from './anamnese.model';
import { AnamneseService, mensagemDeErroAnamnese } from './anamnese.service';

/** Read-only history: finished records can be neither edited nor deleted. */
@Component({
  selector: 'app-anamnese-historico',
  imports: [DatePipe],
  templateUrl: './anamnese-historico.html',
  styleUrl: './anamnese-historico.scss',
})
export class AnamneseHistorico implements OnInit {
  private readonly service = inject(AnamneseService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private consulta?: Subscription;

  readonly clienteId = input.required<number>();

  protected readonly versaoCriada = (
    inject(Location).getState() as { anamneseCriada?: number } | null
  )?.anamneseCriada;

  protected readonly historico = signal<AnamneseResumo[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  protected readonly aberta = signal<number | null>(null);
  protected readonly detalhe = signal<AnamneseDetalhe | null>(null);
  protected readonly erroDetalhe = signal<string | null>(null);

  ngOnInit(): void {
    this.carregar();
  }

  protected carregar(): void {
    this.loading.set(true);
    this.error.set(null);
    this.service
      .listar(this.clienteId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (historico) => {
          this.historico.set(historico);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.error.set(this.tratar(error));
          this.loading.set(false);
        },
      });
  }

  protected alternar(versao: number): void {
    if (this.aberta() === versao) {
      this.fechar();
    } else {
      this.abrir(versao);
    }
  }

  protected abrir(versao: number): void {
    this.fechar();
    this.aberta.set(versao);
    this.consulta = this.service
      .buscarPorVersao(this.clienteId(), versao)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (detalhe) => this.detalhe.set(detalhe),
        error: (error: unknown) => this.erroDetalhe.set(this.tratar(error)),
      });
  }

  /** Drops the answers from memory and ignores a response still on its way. */
  private fechar(): void {
    this.consulta?.unsubscribe();
    this.aberta.set(null);
    this.detalhe.set(null);
    this.erroDetalhe.set(null);
  }

  private tratar(error: unknown): string {
    if (error instanceof HttpErrorResponse && error.status === 401) {
      void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
    }
    return mensagemDeErroAnamnese(error);
  }
}
