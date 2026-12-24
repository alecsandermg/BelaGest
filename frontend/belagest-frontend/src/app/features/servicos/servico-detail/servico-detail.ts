import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { formatarPreco, Servico } from '../servico.model';
import { mensagemDeErro, ServicoService } from '../servico.service';

@Component({
  selector: 'app-servico-detail',
  imports: [DatePipe, RouterLink],
  templateUrl: './servico-detail.html',
  styleUrl: '../servicos.scss',
})
export class ServicoDetail implements OnInit {
  private readonly service = inject(ServicoService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly formatarPreco = formatarPreco;
  protected readonly success = inject(Router).currentNavigation()?.extras.state?.['mensagem'] as
    string | undefined;
  protected readonly servico = signal<Servico | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.service
      .buscar(Number(this.route.snapshot.paramMap.get('id')))
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (servico) => this.servico.set(servico),
        error: (error: unknown) => this.error.set(mensagemDeErro(error, 'carregar')),
      });
  }
}
