import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Cliente } from '../../cliente.model';
import { ClienteService, mensagemDeErro } from '../../cliente.service';
import {
  AVISO_PRIVACIDADE,
  CLASSIFICACOES,
  CONDICOES_PELE,
  HISTORICO_SAUDE,
  Pergunta,
  PERGUNTAS_SIM_NAO,
  PERGUNTAS_TEXTO,
  TERMO,
  TITULO_HISTORICO,
  TITULO_PELE,
} from '../anamnese-ficha';
import { AnamneseItem, AnamneseRequest } from '../anamnese.model';
import { AnamneseService, mensagemDeErroAoSalvar } from '../anamnese.service';

const ETAPA_TERMO = 5;
const ETAPA_ANOTACOES = 6;

/** A note and its date go together. */
function anotacaoCompleta(grupo: AbstractControl): ValidationErrors | null {
  const { texto, data } = grupo.value as { texto: string; data: string };
  if (!!texto.trim() === !!data) return null;
  return data ? { semTexto: true } : { semData: true };
}

/** Agreeing to photographs says nothing about their use: at least one purpose must be chosen. */
function finalidadeDaFoto(grupo: AbstractControl): ValidationErrors | null {
  const { foto, acompanhamento, divulgacao } = grupo.getRawValue();
  return foto === 'Concordo' && !acompanhamento && !divulgacao ? { semFinalidade: true } : null;
}

const formatarData = (iso: string): string => iso.split('-').reverse().join('/');

@Component({
  selector: 'app-anamnese-form',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './anamnese-form.html',
  styleUrl: './anamnese-form.scss',
  host: { '(window:beforeunload)': 'avisarSaida($event)' },
})
export class AnamneseForm implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly service = inject(AnamneseService);
  private readonly clientes = inject(ClienteService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly clienteId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));

  protected readonly simNao = PERGUNTAS_SIM_NAO;
  protected readonly textos = PERGUNTAS_TEXTO;
  protected readonly marcacoes = [
    { grupo: 'saude', titulo: TITULO_HISTORICO, opcoes: HISTORICO_SAUDE, etapa: 2 },
    { grupo: 'pele', titulo: TITULO_PELE, opcoes: CONDICOES_PELE, etapa: 3 },
  ] as const;
  protected readonly classificacoes = CLASSIFICACOES;
  protected readonly termo = TERMO;
  protected readonly aviso = AVISO_PRIVACIDADE;
  protected readonly etapas = [
    'Identificação',
    'Perguntas gerais',
    TITULO_HISTORICO,
    TITULO_PELE,
    'Classificação da pele',
    'Termo e assinaturas',
    'Anotações',
  ];

  protected readonly form = this.fb.group({
    profissao: '',
    dataNascimento: '',
    simNao: this.registro(PERGUNTAS_SIM_NAO, ''),
    textos: this.registro(PERGUNTAS_TEXTO, ''),
    saude: this.registro(HISTORICO_SAUDE, false),
    pele: this.registro(CONDICOES_PELE, false),
    classificacao: this.registro(CLASSIFICACOES, ''),
    consentimento: this.fb.group(
      {
        veracidade: [false, Validators.requiredTrue],
        procedimentos: [false, Validators.requiredTrue],
        foto: ['', Validators.required],
        acompanhamento: false,
        divulgacao: false,
        privacidade: [false, Validators.requiredTrue],
      },
      { validators: finalidadeDaFoto },
    ),
    anotacoes: this.fb.array<FormGroup<{ texto: FormControl<string>; data: FormControl<string> }>>(
      [],
    ),
  });

  protected readonly cliente = signal<Cliente | null>(null);
  protected readonly erroCliente = signal<string | null>(null);
  protected readonly etapa = signal(0);
  protected readonly tentouSalvar = signal(false);
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly sessaoExpirada = signal(false);
  private salvo = false;

  ngOnInit(): void {
    const { foto, acompanhamento, divulgacao } = this.form.controls.consentimento.controls;
    foto.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((valor) => {
      for (const finalidade of [acompanhamento, divulgacao]) {
        if (valor === 'Não concordo') {
          finalidade.setValue(false);
          finalidade.disable();
        } else {
          finalidade.enable();
        }
      }
    });
    this.carregarCliente();
  }

  protected carregarCliente(): void {
    this.erroCliente.set(null);
    this.clientes
      .buscar(this.clienteId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (cliente) => this.cliente.set(cliente),
        error: (error: unknown) => this.erroCliente.set(mensagemDeErro(error, 'carregar')),
      });
  }

  protected ir(etapa: number): void {
    this.etapa.set(etapa);
    window.scrollTo?.({ top: 0 });
  }

  protected limpar(grupo: 'simNao' | 'classificacao', codigo: string): void {
    this.form.controls[grupo].controls[codigo].setValue('');
  }

  protected adicionarAnotacao(): void {
    this.form.controls.anotacoes.push(
      this.fb.group({ texto: '', data: '' }, { validators: anotacaoCompleta }),
    );
  }

  /** Only notes not yet saved can be removed. */
  protected removerAnotacao(indice: number): void {
    this.form.controls.anotacoes.removeAt(indice);
  }

  protected erroDoTermo(campo: 'veracidade' | 'procedimentos' | 'foto' | 'privacidade'): boolean {
    return this.tentouSalvar() && this.form.controls.consentimento.controls[campo].invalid;
  }

  protected salvar(): void {
    const cliente = this.cliente();
    if (!cliente || this.salvando()) return;
    this.tentouSalvar.set(true);
    this.erro.set(null);
    if (this.form.invalid) {
      this.ir(this.form.controls.consentimento.invalid ? ETAPA_TERMO : ETAPA_ANOTACOES);
      this.erro.set('Há campos obrigatórios a preencher antes de salvar.');
      return;
    }

    this.salvando.set(true);
    // Not cancelled on destroy: aborting a POST would not undo it on the server
    this.service.criar(this.clienteId, this.montar(cliente)).subscribe({
      next: ({ versao }) => {
        this.salvo = true;
        void this.router.navigate(['/clientes', this.clienteId], {
          state: { anamneseCriada: versao },
        });
      },
      error: (error: unknown) => {
        this.salvando.set(false);
        this.sessaoExpirada.set(error instanceof HttpErrorResponse && error.status === 401);
        this.erro.set(mensagemDeErroAoSalvar(error));
      },
    });
  }

  /** Used by the route guard: a long form must not be lost by accident. */
  podeSair(): boolean {
    return (
      this.salvo ||
      !this.form.dirty ||
      window.confirm('Sair sem salvar? O preenchimento desta anamnese será perdido.')
    );
  }

  protected avisarSaida(evento: BeforeUnloadEvent): void {
    if (!this.salvo && this.form.dirty) evento.preventDefault();
  }

  protected formatarData = formatarData;

  private registro<T extends string | boolean>(
    perguntas: readonly Pergunta[],
    inicial: T,
  ) {
    return this.fb.record(
      Object.fromEntries(
        perguntas.map((p) => [p.codigo, this.fb.control(inicial as string | boolean)]),
      ) as Record<string, FormControl<T extends string ? string : boolean>>,
    );
  }

  /** One item per answer and per marked option; blank fields are not sent. */
  private montar(cliente: Cliente): AnamneseRequest {
    const valores = this.form.getRawValue();
    const respostas: AnamneseItem[] = [];
    const incluir = (
      codigoPergunta: string,
      pergunta: string,
      resposta: string,
      detalhes: string | null = null,
    ) => {
      if (resposta.trim()) {
        respostas.push({ codigoPergunta, pergunta, resposta: resposta.trim(), detalhes });
      }
    };
    const nascimento = cliente.dataNascimento ?? valores.dataNascimento;

    incluir('NOME', 'Nome', cliente.nome);
    incluir('DATA_NASCIMENTO', 'Data de nascimento', nascimento ? formatarData(nascimento) : '');
    incluir('TELEFONE', 'Telefone', cliente.telefone);
    incluir('PROFISSAO', 'Profissão', valores.profissao);
    for (const p of PERGUNTAS_SIM_NAO) incluir(p.codigo, p.texto, valores.simNao[p.codigo]);
    for (const p of PERGUNTAS_TEXTO) incluir(p.codigo, p.texto, valores.textos[p.codigo]);
    for (const { grupo, titulo, opcoes } of this.marcacoes) {
      for (const o of opcoes) {
        if (valores[grupo][o.codigo]) incluir(o.codigo, titulo, o.texto);
      }
    }
    for (const c of CLASSIFICACOES) incluir(c.codigo, c.texto, valores.classificacao[c.codigo]);

    const { foto, acompanhamento, divulgacao } = valores.consentimento;
    const autorizacao = (marcado: boolean) => (marcado ? 'Autorizado' : 'Não autorizado');
    incluir('AUTORIZACAO_PROCEDIMENTOS', TERMO.procedimentos, 'Concordo');
    incluir('FOTO_REGISTRO', 'Registro fotográfico (antes/depois)', foto);
    incluir('FOTO_ACOMPANHAMENTO', TERMO.acompanhamento, autorizacao(acompanhamento));
    incluir('FOTO_DIVULGACAO', TERMO.divulgacao, autorizacao(divulgacao));

    valores.anotacoes
      .filter((a) => a.texto.trim())
      .forEach((a, i) =>
        incluir(`ANOTACAO_${i + 1}`, 'Anotações', a.texto, `Data: ${formatarData(a.data)}`),
      );

    return {
      declaracaoVeracidade: valores.consentimento.veracidade,
      versaoAvisoPrivacidade: AVISO_PRIVACIDADE.versao,
      respostas,
    };
  }
}
