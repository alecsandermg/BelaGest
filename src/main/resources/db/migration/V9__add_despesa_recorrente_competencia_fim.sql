-- Fim opcional da despesa recorrente: primeiro dia do mês da última competência a gerar.
-- A V7 só tem o início (competencia_inicio); sem esta coluna não há como encerrar uma
-- recorrência numa competência sem desativá-la. Nulo significa sem data final.
ALTER TABLE despesa_recorrente ADD COLUMN competencia_fim DATE;

ALTER TABLE despesa_recorrente ADD CONSTRAINT ck_recorrente_competencia_fim_primeiro_dia
    CHECK (competencia_fim IS NULL OR EXTRACT(DAY FROM competencia_fim) = 1);
ALTER TABLE despesa_recorrente ADD CONSTRAINT ck_recorrente_competencia_fim_apos_inicio
    CHECK (competencia_fim IS NULL OR competencia_fim >= competencia_inicio);
