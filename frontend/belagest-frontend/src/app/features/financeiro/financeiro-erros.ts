import { HttpErrorResponse } from '@angular/common/http';

export interface ErroContexto {
  /** Infinitive phrase for the generic failure, e.g. "salvar a categoria". */
  acao: string;
  /** Shown on 404 when the backend sends no message. */
  naoEncontrado: string;
  /** Shown on 409 when the backend sends no message. */
  conflito?: string;
}

/**
 * Translates an HTTP failure into a user-facing Portuguese message. The backend sends curated
 * messages on 400/404/409 (`{ message }`); anything else becomes generic text, never a raw exception.
 */
export function mensagemDeErroApi(error: unknown, contexto: ErroContexto): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  const daApi =
    error instanceof HttpErrorResponse && typeof error.error?.message === 'string'
      ? (error.error.message as string)
      : null;

  if (status === 401) return 'Sua sessão expirou. Entre novamente para continuar.';
  if (status === 404) return daApi ?? contexto.naoEncontrado;
  if (status === 409)
    return daApi ?? contexto.conflito ?? 'Esta operação conflita com o estado atual dos dados. Atualize a página e tente novamente.';
  if (status === 400) return daApi ?? 'Verifique os dados informados e tente novamente.';
  if (status === 0)
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';
  return `Não foi possível ${contexto.acao}. Tente novamente em instantes.`;
}

/** Field errors of a 400 response: `[{ field, message }]`. */
export function errosDeCampos(error: unknown): { field: string; message: string }[] {
  const campos: unknown = error instanceof HttpErrorResponse ? error.error?.errors : null;
  if (!Array.isArray(campos)) return [];
  return campos.filter(
    (c): c is { field: string; message: string } =>
      typeof c?.field === 'string' && typeof c?.message === 'string',
  );
}
