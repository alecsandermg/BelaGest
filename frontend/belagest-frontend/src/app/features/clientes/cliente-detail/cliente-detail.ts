import { DatePipe } from '@angular/common';
import { Component, inject, OnInit, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AnamneseHistorico } from '../anamnese/anamnese-historico';
import { Cliente } from '../cliente.model';
import { ClienteService, mensagemDeErro } from '../cliente.service';

@Component({
  selector: 'app-cliente-detail',
  imports: [AnamneseHistorico, DatePipe, RouterLink],
  templateUrl: './cliente-detail.html',
  styleUrl: './cliente-detail.scss',
})
export class ClienteDetail implements OnInit {
  private readonly service = inject(ClienteService);
  private readonly route = inject(ActivatedRoute);

  protected readonly cliente = signal<Cliente | null>(null);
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
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (cliente) => this.cliente.set(cliente),
        error: (error: unknown) => this.error.set(mensagemDeErro(error, 'carregar')),
      });
  }

  /** LocalDate has no time zone: parsing it as a Date would shift the day. */
  protected formatDate(iso: string): string {
    const [ano, mes, dia] = iso.split('-');
    return `${dia}/${mes}/${ano}`;
  }
}
