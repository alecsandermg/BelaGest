export interface LoginRequest {
  email: string;
  senha: string;
}

/** Body of UsuarioCadastroDTO. */
export interface CadastroRequest {
  nome: string;
  email: string;
  senha: string;
  telefone: string | null;
  nomeNegocio: string | null;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: 'Bearer';
  expiresIn: number;
}
