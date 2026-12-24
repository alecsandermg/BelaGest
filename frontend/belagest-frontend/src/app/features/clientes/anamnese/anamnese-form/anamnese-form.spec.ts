import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../../environments/environment';
import { AnamneseHistorico } from '../anamnese-historico';
import { AnamneseForm } from './anamnese-form';

@Component({
  imports: [AnamneseHistorico],
  template: '<app-anamnese-historico [clienteId]="3" />',
})
class PaginaDaCliente {}

const CLIENTE = `${environment.apiUrl}/api/clientes/3`;
const ANAMNESES = `${CLIENTE}/anamneses`;

const cliente = {
  id: 3,
  nome: 'Ana Souza',
  telefone: '11999990000',
  email: null,
  dataNascimento: '1990-02-03',
  observacoes: null,
  dataCriacao: '2026-01-01T10:00:00',
  dataAtualizacao: '2026-01-01T10:00:00',
};

describe('AnamneseForm', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const texto = () => el().textContent!.replace(/\s+/g, ' ');
  const botao = (nome: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent!.trim() === nome)!;
  const click = (alvo: HTMLElement) => {
    alvo.click();
    harness.detectChanges();
  };
  /** The label of an option, scoped to the fieldset with the given legend. */
  const opcao = (rotulo: string, legenda?: string) => {
    const escopo = legenda
      ? Array.from(el().querySelectorAll('fieldset')).find((f) =>
          f.querySelector('legend')!.textContent!.includes(legenda),
        )!
      : el();
    return Array.from(escopo.querySelectorAll('label.option'))
      .find((l) => l.textContent!.replace(/\s+/g, ' ').trim() === rotulo)!
      .querySelector('input')!;
  };
  const escrever = (seletor: string, valor: string) => {
    const campo = el().querySelector<HTMLInputElement>(seletor)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    harness.detectChanges();
  };
  const irParaAnotacoes = () => click(botao('7. Anotações'));
  const salvar = () => {
    irParaAnotacoes();
    click(botao('Salvar anamnese'));
  };
  const aceitarTermo = () => {
    click(opcao('1. As informações fornecidas são verdadeiras;'));
    click(
      opcao(
        '2. Autorizo a realização dos procedimentos estéticos indicados, cientes dos riscos e benefícios;',
      ),
    );
    click(opcao('Não concordo'));
    click(opcao('Li o aviso de privacidade'));
  };
  const envio = () => http.expectOne({ url: ANAMNESES, method: 'POST' });
  const item = (corpo: any, codigo: string) =>
    corpo.respostas.find((r: any) => r.codigoPergunta === codigo);

  const abrir = async (dados: object = cliente) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/clientes/3/anamneses/nova');
    http.expectOne(CLIENTE).flush(dados);
    harness.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'clientes/:id', component: PaginaDaCliente },
          {
            path: 'clientes/:id/anamneses/nova',
            component: AnamneseForm,
            canDeactivate: [(c: AnamneseForm) => c.podeSair()],
          },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.restoreAllMocks();
  });

  it('renders every section, question and option of the paper form, in order', async () => {
    await abrir();

    const secoes = Array.from(el().querySelectorAll('.steps__item')).map((b) =>
      b.textContent!.trim(),
    );
    expect(secoes).toEqual([
      '1. Identificação',
      '2. Perguntas gerais',
      '3. Histórico de saúde',
      '4. Condições da pele',
      '5. Classificação da pele',
      '6. Termo e assinaturas',
      '7. Anotações',
    ]);
    const legendas = Array.from(el().querySelectorAll('.choice legend')).map((l) =>
      l.textContent!.trim(),
    );
    expect(legendas.slice(0, 7)).toEqual([
      'Utiliza lentes de contato?',
      'Tem marcapasso?',
      'Tem epilepsia/convulsões?',
      'É tabagista?',
      'Tem intestino regulado?',
      'Está gestante?',
      'Tem alterações cardíacas?',
    ]);
    expect(
      Array.from(el().querySelectorAll('textarea')).map(
        (t) => el().querySelector(`label[for="${t.id}"]`)!.textContent,
      ),
    ).toEqual([
      'Tem tratamento facial anterior?',
      'Toma água com frequência?',
      'Ingere bebidas alcoólicas?',
      'Se expõe ao sol com muita frequência?',
      'Utiliza filtro solar?',
      'Tem boa qualidade de sono?',
      'Pratica atividade física?',
      'Possui prótese corporal/facial?',
      'Utiliza cremes ou loções faciais?',
      'Utiliza algum medicamento?',
      'Possui algum tipo de alergia?',
      'Possui uma boa alimentação?',
      'Tem problemas de pele?',
      'Produtos que já causaram irritação:',
      'Já usou Roacutan (isotretinoína)? Se sim, quando?',
      'Tem problema de coagulação ou cicatrização?',
    ]);
    const marcacoes = Array.from(el().querySelectorAll('.grid')).map((g) =>
      Array.from(g.querySelectorAll('label')).map((l) => l.textContent!.trim()),
    );
    expect(marcacoes[0]).toEqual(['Diabetes', 'Hipertensão', 'Lúpus', 'Herpes']);
    expect(marcacoes[1].join(',')).toBe(
      'Milium,Foliculite,Hipertricose,Papilona,Nódulos,Comedão,Queratose,Ptose,Efélides,Vibices,' +
        'Pápula,Cicatriz,Rugas,Bolhas,Telangiectasia,Pústula,Atrofia,Acromia,Abcessos,' +
        'Hipocromia,Cisto,Xantelasma,Hipercromia,Hirsutismo',
    );
    for (const esperado of [
      'Oleosidade: Alípica Lipídica Normal Seborreica',
      'Espessura da pele: Espessa Fina Muito fina',
      'Fototipo: 1 2 3 4 5',
      'Acne grau: 1 2 3 4',
      'Hidratação: Desidratada Normal',
      'TERMO DE CONSENTIMENTO, RESPONSABILIDADE E AUTORIZAÇÃO DE USO DE IMAGEM',
      'Declaro que:',
      'Acompanhamento do meu tratamento',
      'Divulgação em redes sociais, site ou materiais institucionais',
      'Assinatura do Cliente, Data e Assinatura do Profissional',
    ]) {
      expect(texto()).toContain(esperado);
    }
    expect(texto()).toContain('Ana Souza');
    expect(texto()).toContain('03/02/1990');
  });

  it('keeps one choice in radio groups, several in checkboxes, and allows clearing', async () => {
    await abrir();

    click(opcao('SIM', 'Tem marcapasso?'));
    click(opcao('NÃO', 'Tem marcapasso?'));
    expect(opcao('SIM', 'Tem marcapasso?').checked).toBe(false);
    click(el().querySelector<HTMLElement>('[aria-label="Limpar resposta: Tem marcapasso?"]')!);
    expect(opcao('NÃO', 'Tem marcapasso?').checked).toBe(false);

    click(opcao('1', 'Fototipo'));
    click(opcao('3', 'Fototipo'));
    expect(opcao('1', 'Fototipo').checked).toBe(false);
    expect(opcao('1', 'Acne grau').checked).toBe(false);

    click(opcao('Diabetes'));
    click(opcao('Herpes'));
    expect(opcao('Diabetes').checked && opcao('Herpes').checked).toBe(true);
  });

  it('requires the declarations, the photo choice and the privacy notice', async () => {
    await abrir();
    salvar();

    expect(texto()).toContain('Confirme a declaração de veracidade.');
    expect(texto()).toContain('Confirme a autorização dos procedimentos.');
    expect(texto()).toContain('Escolha “Concordo” ou “Não concordo”.');
    expect(texto()).toContain('Confirme a leitura do aviso de privacidade.');
    expect(botao('6. Termo e assinaturas').getAttribute('aria-current')).toBe('step');
  });

  it('asks for a purpose when photos are accepted, and blocks purposes when refused', async () => {
    await abrir();
    aceitarTermo();
    click(opcao('Concordo'));
    salvar();
    expect(texto()).toContain('Marque ao menos uma finalidade');

    click(opcao('Divulgação em redes sociais, site ou materiais institucionais'));
    click(opcao('Não concordo'));
    const divulgacao = opcao('Divulgação em redes sociais, site ou materiais institucionais');
    expect(divulgacao.disabled).toBe(true);
    expect(divulgacao.checked).toBe(false);
  });

  it('requires a date for each note', async () => {
    await abrir();
    aceitarTermo();
    irParaAnotacoes();
    click(botao('Adicionar anotação'));
    escrever('#anotacao-0', 'Pele reativa');
    click(botao('Salvar anamnese'));

    expect(texto()).toContain('Informe a data da anotação.');
  });

  it('sends each answer, option, consent and note as its own item', async () => {
    await abrir();
    escrever('#profissao', '  Professora ');
    click(opcao('NÃO', 'Está gestante?'));
    escrever('#ALERGIA', 'Látex');
    escrever('#AGUA', '   ');
    click(opcao('Diabetes'));
    click(opcao('Lúpus'));
    click(opcao('Nódulos'));
    click(opcao('Lipídica', 'Oleosidade'));
    aceitarTermo();
    click(opcao('Concordo'));
    click(opcao('Acompanhamento do meu tratamento'));
    irParaAnotacoes();
    for (const [i, nota] of ['Primeira', 'Segunda'].entries()) {
      click(botao('Adicionar anotação'));
      escrever(`#anotacao-${i}`, nota);
      escrever(`#data-${i}`, `2026-12-0${i + 1}`);
    }
    click(botao('Salvar anamnese'));

    const req = envio();
    const corpo = req.request.body;
    expect(corpo.declaracaoVeracidade).toBe(true);
    expect(corpo.versaoAvisoPrivacidade).toBe('provisorio-1');
    expect(corpo).not.toHaveProperty('versao');
    expect(corpo.respostas.map((r: any) => r.codigoPergunta)).toEqual([
      'NOME',
      'DATA_NASCIMENTO',
      'TELEFONE',
      'PROFISSAO',
      'GESTANTE',
      'ALERGIA',
      'HISTORICO_DIABETES',
      'HISTORICO_LUPUS',
      'PELE_NODULOS',
      'OLEOSIDADE',
      'AUTORIZACAO_PROCEDIMENTOS',
      'FOTO_REGISTRO',
      'FOTO_ACOMPANHAMENTO',
      'FOTO_DIVULGACAO',
      'ANOTACAO_1',
      'ANOTACAO_2',
    ]);
    expect(item(corpo, 'PROFISSAO').resposta).toBe('Professora');
    expect(item(corpo, 'HISTORICO_LUPUS')).toEqual({
      codigoPergunta: 'HISTORICO_LUPUS',
      pergunta: 'Histórico de saúde',
      resposta: 'Lúpus',
      detalhes: null,
    });
    expect(item(corpo, 'FOTO_ACOMPANHAMENTO').resposta).toBe('Autorizado');
    expect(item(corpo, 'FOTO_DIVULGACAO').resposta).toBe('Não autorizado');
    expect(item(corpo, 'ANOTACAO_2').detalhes).toBe('Data: 02/12/2026');
    for (const r of corpo.respostas) {
      expect(r.pergunta.length).toBeLessThanOrEqual(255);
      expect(r.codigoPergunta.length).toBeLessThanOrEqual(60);
    }
    req.flush(null, { status: 500, statusText: 'Error' });
  });

  it('records a birth date missing from the client without updating the client', async () => {
    await abrir({ ...cliente, dataNascimento: null });
    escrever('#nascimento', '1985-07-20');
    aceitarTermo();
    salvar();

    const req = envio();
    expect(item(req.request.body, 'DATA_NASCIMENTO').resposta).toBe('20/07/1985');
    req.flush(null, { status: 500, statusText: 'Error' });
  });

  it('submits once, then returns to a refreshed history', async () => {
    await abrir();
    aceitarTermo();
    salvar();
    click(botao('Salvando…'));
    expect(botao('Salvando…').disabled).toBe(true);
    envio().flush({ versao: 2 });
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).toBe('/clientes/3');
    http.expectOne(ANAMNESES).flush([
      {
        id: 20,
        versao: 2,
        dataEnvio: '2026-12-22T10:00:00',
        dataConfirmacao: '2026-12-22T10:00:00',
        versaoAvisoPrivacidade: 'provisorio-1',
      },
    ]);
    harness.detectChanges();
    expect(texto()).toContain('Anamnese salva como versão 2.');
    expect(texto()).toContain('Versão 2');
  });

  it.each([
    [400, 'Confira os dados'],
    [401, 'sessão expirou'],
    [403, 'não tem permissão'],
    [404, 'Cliente não encontrada'],
    [500, 'confira o histórico'],
  ])('keeps everything typed after a %s and allows retrying', async (status, mensagem) => {
    await abrir();
    escrever('#ALERGIA', 'Látex');
    aceitarTermo();
    salvar();
    envio().flush(null, { status, statusText: 'Error' });
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')!.textContent).toContain(mensagem);
    expect(el().querySelector<HTMLTextAreaElement>('#ALERGIA')!.value).toBe('Látex');
    click(botao('Salvar anamnese'));
    expect(item(envio().request.body, 'ALERGIA').resposta).toBe('Látex');
  });

  it('asks before discarding what was typed', async () => {
    await abrir();
    escrever('#profissao', 'Professora');
    const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(false);

    await harness.navigateByUrl('/clientes/3');

    expect(confirmar).toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/clientes/3/anamneses/nova');
  });
});
