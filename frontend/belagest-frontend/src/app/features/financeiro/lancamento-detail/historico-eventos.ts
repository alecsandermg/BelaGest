import { formatarDataCivil } from '../../agendamentos/agendamento-datas';
import { StatusLancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import { HistoricoLancamento, STATUS_ROTULOS } from '../lancamento.model';

export interface EventoExibido {
  id: number;
  titulo: string;
  detalhes: string[];
  motivo: string | null;
  quando: string;
}

const texto = (valor: unknown, vazio: string): string =>
  typeof valor === 'string' && valor.trim() ? `“${valor}”` : vazio;

const moeda = (valor: unknown): string => {
  const numero = typeof valor === 'number' ? valor : Number(valor);
  return Number.isFinite(numero) ? formatarMoeda(numero) : '—';
};

const data = (valor: unknown): string =>
  typeof valor === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(valor) ? formatarDataCivil(valor) : 'sem data';

const rotuloStatus = (status: StatusLancamento | null): string =>
  status ? STATUS_ROTULOS[status] : '—';

/** Campos de uma edição que a usuária reconhece; ids internos viram só "alterado". */
const DESCRICOES_DE_CAMPO: Record<string, (de: unknown, para: unknown) => string> = {
  descricao: (de, para) => `Descrição: ${texto(de, 'vazia')} → ${texto(para, 'vazia')}`,
  valor: (de, para) => `Valor: ${moeda(de)} → ${moeda(para)}`,
  dataVencimento: (de, para) => `Vencimento: ${data(de)} → ${data(para)}`,
  categoriaId: () => 'Categoria alterada',
  observacoes: () => 'Observações alteradas',
  clienteId: () => 'Cliente alterado',
};

/** Turns a backend history event into user-facing text, without technical identifiers. */
export function descreverEvento(
  evento: HistoricoLancamento,
  formatarQuando: (instante: string) => string,
): EventoExibido {
  let titulo: string;
  const detalhes: string[] = [];

  switch (evento.tipoEvento) {
    case 'CRIACAO':
      titulo =
        evento.origem === 'GERACAO_RECORRENCIA'
          ? 'Gerado automaticamente pela despesa recorrente'
          : evento.statusNovo === 'PAGO'
            ? 'Lançamento criado já como pago'
            : 'Lançamento criado';
      break;
    case 'EDICAO':
      titulo = 'Lançamento editado';
      for (const [campo, mudanca] of Object.entries(evento.alteracoes ?? {})) {
        const descrever = DESCRICOES_DE_CAMPO[campo];
        if (descrever) detalhes.push(descrever(mudanca?.de, mudanca?.para));
      }
      break;
    case 'TRANSICAO_STATUS':
      if (evento.statusAnterior === 'PENDENTE' && evento.statusNovo === 'PAGO') {
        titulo = 'Pagamento registrado';
      } else if (evento.statusNovo === 'CANCELADO') {
        titulo =
          evento.origem === 'CANCELAMENTO_AGENDAMENTO'
            ? 'Cancelado junto com o agendamento'
            : 'Lançamento cancelado';
      } else {
        titulo = `Status alterado de ${rotuloStatus(evento.statusAnterior)} para ${rotuloStatus(evento.statusNovo)}`;
      }
      break;
    default:
      titulo = 'Evento registrado';
  }

  return {
    id: evento.id,
    titulo,
    detalhes,
    motivo: evento.motivo,
    quando: formatarQuando(evento.dataAlteracao),
  };
}
