import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { finalize, Observable, Subscription } from 'rxjs';
import { formatarPreco, Servico } from '../servico.model';
import { mensagemDeErro, ServicoService } from '../servico.service';

@Component({
  selector: 'app-servicos-list',
  imports: [RouterLink],
  templateUrl: './servicos-list.html',
  styleUrl: '../servicos.scss',
})
export class ServicosList implements OnInit {
  private readonly service = inject(ServicoService);
  private readonly destroyRef = inject(DestroyRef);
  private loadSubscription?: Subscription;

  protected readonly formatarPreco = formatarPreco;
  protected readonly servicos = signal<Servico[]>([]);
  protected readonly incluirInativos = signal(false);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly success = signal<string | null>(null);
  protected readonly confirmingId = signal<number | null>(null);
  protected readonly changingId = signal<number | null>(null);

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loadSubscription?.unsubscribe();
    this.loading.set(true);
    this.loadError.set(null);
    this.loadSubscription = this.service
      .listar(this.incluirInativos())
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (servicos) => this.servicos.set(servicos),
        error: (error: unknown) => this.loadError.set(mensagemDeErro(error, 'carregar')),
      });
  }

  protected onFilter(event: Event): void {
    this.incluirInativos.set((event.target as HTMLInputElement).checked);
    this.confirmingId.set(null);
    this.actionError.set(null);
    this.success.set(null);
    this.load();
  }

  protected askChange(id: number): void {
    this.actionError.set(null);
    this.success.set(null);
    this.confirmingId.set(id);
  }

  protected cancelChange(): void {
    this.confirmingId.set(null);
  }

  protected confirmChange(servico: Servico): void {
    if (this.changingId() !== null) return;
    this.changingId.set(servico.id);
    this.actionError.set(null);
    const request: Observable<void | Servico> = servico.ativo
      ? this.service.desativar(servico.id)
      : this.service.alterarAtivacao(servico.id, true);
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.changingId.set(null)),
      )
      .subscribe({
        next: () => {
          this.servicos.update((lista) =>
            lista
              .map((item) => (item.id === servico.id ? { ...item, ativo: !servico.ativo } : item))
              .filter((item) => this.incluirInativos() || item.ativo),
          );
          this.confirmingId.set(null);
          this.success.set(
            servico.ativo ? 'Serviço desativado com sucesso.' : 'Serviço reativado com sucesso.',
          );
        },
        error: (error: unknown) => {
          this.confirmingId.set(null);
          this.actionError.set(mensagemDeErro(error, 'ativacao'));
        },
      });
  }
}
