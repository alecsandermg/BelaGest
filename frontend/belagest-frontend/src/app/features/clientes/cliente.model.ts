/** Mirrors ClienteRespostaDTO. Dates are ISO strings (LocalDate / LocalDateTime). */
export interface Cliente {
  id: number;
  nome: string;
  telefone: string;
  email: string | null;
  dataNascimento: string | null;
  observacoes: string | null;
  dataCriacao: string;
  dataAtualizacao: string;
}

/** Body of ClienteCadastroDTO and ClienteAtualizacaoDTO (identical; PUT replaces all fields). */
export interface ClienteRequest {
  nome: string;
  telefone: string;
  email: string | null;
  dataNascimento: string | null;
  observacoes: string | null;
}
