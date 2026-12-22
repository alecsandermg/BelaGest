/**
 * "Ficha de Anamnese para Estética Facial", as on paper. The API stores free items, so this file
 * defines their codes. Codes are permanent: saved records keep them.
 */
export interface Pergunta {
  codigo: string;
  texto: string;
}

export const PERGUNTAS_SIM_NAO: readonly Pergunta[] = [
  { codigo: 'LENTES_CONTATO', texto: 'Utiliza lentes de contato?' },
  { codigo: 'MARCAPASSO', texto: 'Tem marcapasso?' },
  { codigo: 'EPILEPSIA', texto: 'Tem epilepsia/convulsões?' },
  { codigo: 'TABAGISTA', texto: 'É tabagista?' },
  { codigo: 'INTESTINO_REGULADO', texto: 'Tem intestino regulado?' },
  { codigo: 'GESTANTE', texto: 'Está gestante?' },
  { codigo: 'ALTERACOES_CARDIACAS', texto: 'Tem alterações cardíacas?' },
];

export const PERGUNTAS_TEXTO: readonly Pergunta[] = [
  { codigo: 'TRATAMENTO_FACIAL_ANTERIOR', texto: 'Tem tratamento facial anterior?' },
  { codigo: 'AGUA', texto: 'Toma água com frequência?' },
  { codigo: 'BEBIDAS_ALCOOLICAS', texto: 'Ingere bebidas alcoólicas?' },
  { codigo: 'EXPOSICAO_SOL', texto: 'Se expõe ao sol com muita frequência?' },
  { codigo: 'FILTRO_SOLAR', texto: 'Utiliza filtro solar?' },
  { codigo: 'SONO', texto: 'Tem boa qualidade de sono?' },
  { codigo: 'ATIVIDADE_FISICA', texto: 'Pratica atividade física?' },
  { codigo: 'PROTESE', texto: 'Possui prótese corporal/facial?' },
  { codigo: 'CREMES_LOCOES', texto: 'Utiliza cremes ou loções faciais?' },
  { codigo: 'MEDICAMENTO', texto: 'Utiliza algum medicamento?' },
  { codigo: 'ALERGIA', texto: 'Possui algum tipo de alergia?' },
  { codigo: 'ALIMENTACAO', texto: 'Possui uma boa alimentação?' },
  { codigo: 'PROBLEMAS_PELE', texto: 'Tem problemas de pele?' },
  { codigo: 'PRODUTOS_IRRITACAO', texto: 'Produtos que já causaram irritação:' },
  { codigo: 'ROACUTAN', texto: 'Já usou Roacutan (isotretinoína)? Se sim, quando?' },
  { codigo: 'COAGULACAO_CICATRIZACAO', texto: 'Tem problema de coagulação ou cicatrização?' },
];

export const TITULO_HISTORICO = 'Histórico de saúde';

export const HISTORICO_SAUDE: readonly Pergunta[] = [
  { codigo: 'HISTORICO_DIABETES', texto: 'Diabetes' },
  { codigo: 'HISTORICO_HIPERTENSAO', texto: 'Hipertensão' },
  { codigo: 'HISTORICO_LUPUS', texto: 'Lúpus' },
  { codigo: 'HISTORICO_HERPES', texto: 'Herpes' },
];

export const TITULO_PELE = 'Condições da pele';

export const CONDICOES_PELE: readonly Pergunta[] = [
  'Milium',
  'Foliculite',
  'Hipertricose',
  'Papilona',
  'Nódulos',
  'Comedão',
  'Queratose',
  'Ptose',
  'Efélides',
  'Vibices',
  'Pápula',
  'Cicatriz',
  'Rugas',
  'Bolhas',
  'Telangiectasia',
  'Pústula',
  'Atrofia',
  'Acromia',
  'Abcessos',
  'Hipocromia',
  'Cisto',
  'Xantelasma',
  'Hipercromia',
  'Hirsutismo',
].map((texto) => ({
  codigo: `PELE_${texto.normalize('NFD').replace(/\p{M}/gu, '').toUpperCase()}`,
  texto,
}));

export const CLASSIFICACOES: readonly (Pergunta & { opcoes: readonly string[] })[] = [
  {
    codigo: 'OLEOSIDADE',
    texto: 'Oleosidade',
    opcoes: ['Alípica', 'Lipídica', 'Normal', 'Seborreica'],
  },
  { codigo: 'ESPESSURA_PELE', texto: 'Espessura da pele', opcoes: ['Espessa', 'Fina', 'Muito fina'] },
  { codigo: 'FOTOTIPO', texto: 'Fototipo', opcoes: ['1', '2', '3', '4', '5'] },
  { codigo: 'ACNE_GRAU', texto: 'Acne grau', opcoes: ['1', '2', '3', '4'] },
  { codigo: 'HIDRATACAO', texto: 'Hidratação', opcoes: ['Desidratada', 'Normal'] },
];

export const TERMO = {
  titulo: 'TERMO DE CONSENTIMENTO, RESPONSABILIDADE E AUTORIZAÇÃO DE USO DE IMAGEM',
  veracidade: 'As informações fornecidas são verdadeiras;',
  procedimentos:
    'Autorizo a realização dos procedimentos estéticos indicados, cientes dos riscos e benefícios;',
  foto: 'com o registro fotográfico (antes/depois) para:',
  acompanhamento: 'Acompanhamento do meu tratamento',
  divulgacao: 'Divulgação em redes sociais, site ou materiais institucionais',
} as const;

/** Provisional until the owner supplies the official notice; a new text needs a new version. */
export const AVISO_PRIVACIDADE = {
  versao: 'provisorio-1',
  texto:
    'As informações desta ficha, incluindo dados de saúde, são coletadas para o seu atendimento ' +
    'estético e ficam registradas no sistema BelaGest. Em caso de dúvidas sobre o uso dos seus ' +
    'dados, fale com a profissional responsável.',
} as const;
