import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { Cliente } from '../cliente.model';
import { ClienteService, mensagemDeErro } from '../cliente.service';

const normalizar = (valor: string) =>
  valor
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .trim();

@Component({
  selector: 'app-clientes-list',
  imports: [RouterLink],
  templateUrl: './clientes-list.html',
  styleUrl: './clientes-list.scss',
})
export class ClientesList implements OnInit {
  private readonly service = inject(ClienteService);

  protected readonly clientes = signal<Cliente[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly search = signal('');
  protected readonly confirmingId = signal<number | null>(null);
  protected readonly deletingId = signal<number | null>(null);

  protected readonly filtered = computed(() => {
    const termo = normalizar(this.search());
    if (!termo) {
      return this.clientes();
    }
    const digitos = termo.replace(/\D/g, '');
    return this.clientes().filter(
      (c) =>
        normalizar(c.nome).includes(termo) ||
        c.telefone.toLowerCase().includes(termo) ||
        (digitos.length > 0 && c.telefone.replace(/\D/g, '').includes(digitos)),
    );
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.service
      .listar()
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (lista) => this.clientes.set(lista),
        error: (error: unknown) => this.loadError.set(mensagemDeErro(error, 'carregar')),
      });
  }

  protected onSearch(event: Event): void {
    this.search.set((event.target as HTMLInputElement).value);
  }

  protected askDelete(id: number): void {
    this.actionError.set(null);
    this.confirmingId.set(id);
  }

  protected cancelDelete(): void {
    this.confirmingId.set(null);
  }

  protected confirmDelete(cliente: Cliente): void {
    if (this.deletingId() !== null) {
      return;
    }
    this.deletingId.set(cliente.id);
    this.actionError.set(null);
    this.service
      .excluir(cliente.id)
      .pipe(finalize(() => this.deletingId.set(null)))
      .subscribe({
        next: () => {
          this.clientes.update((lista) => lista.filter((c) => c.id !== cliente.id));
          this.confirmingId.set(null);
        },
        error: (error: unknown) => {
          this.confirmingId.set(null);
          this.actionError.set(mensagemDeErro(error, 'excluir'));
          // A 404 means it is already gone, so drop it from the list.
          if ((error as { status?: number }).status === 404) {
            this.clientes.update((lista) => lista.filter((c) => c.id !== cliente.id));
          }
        },
      });
  }
}
