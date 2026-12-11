export interface Servico {
  id: number;
  nome: string;
  descricao: string | null;
  preco: number;
  duracaoMinutos: number;
  ativo: boolean;
  dataCriacao: string;
  dataAtualizacao: string;
}

export interface ServicoRequest {
  nome: string;
  descricao: string | null;
  preco: number;
  duracaoMinutos: number;
}

export interface ServicoAtivacaoRequest {
  ativo: boolean;
}

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
export const formatarPreco = (preco: number): string => moeda.format(preco);
