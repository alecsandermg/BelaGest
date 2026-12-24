/** Mirrors AnamneseResumoDTO: one entry of the history, without the health answers. */
export interface AnamneseResumo {
  id: number;
  versao: number;
  dataEnvio: string;
  dataConfirmacao: string;
  versaoAvisoPrivacidade: string;
}

/** Mirrors AnamneseItemDTO. */
export interface AnamneseItem {
  codigoPergunta: string;
  pergunta: string;
  resposta: string;
  detalhes: string | null;
}

/** Body of AnamneseCriacaoDTO; the server assigns the version and the dates. */
export interface AnamneseRequest {
  declaracaoVeracidade: boolean;
  versaoAvisoPrivacidade: string;
  respostas: AnamneseItem[];
}

/** Mirrors AnamneseDetalheDTO. */
export interface AnamneseDetalhe extends AnamneseResumo {
  clienteId: number;
  dataCriacao: string;
  declaracaoVeracidade: boolean;
  respostas: AnamneseItem[];
}
