-- Idempotência de operações compostas (hoje: cancelamento de agendamento com estornos).
--
-- A chave de idempotência dos lançamentos fica na própria linha gravada (chave_idempotencia, V7),
-- o que não serve a uma operação que pode não criar nenhum lançamento (cancelamento sem estornos)
-- ou criar vários. Esta tabela guarda a chave da operação inteira: a usuária, a impressão digital
-- (SHA-256) da requisição e o recurso afetado. A chave primária impede que duas requisições
-- concorrentes registrem a mesma chave.

CREATE TABLE operacao_idempotente (
    usuario_id BIGINT NOT NULL,
    chave UUID NOT NULL,
    operacao VARCHAR(30) NOT NULL,
    impressao CHAR(64) NOT NULL,
    recurso_id BIGINT NOT NULL,
    data_criacao TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_operacao_idempotente PRIMARY KEY (usuario_id, chave),
    CONSTRAINT fk_operacao_idempotente_usuario FOREIGN KEY (usuario_id) REFERENCES usuario (id),
    CONSTRAINT ck_operacao_idempotente_operacao CHECK (operacao IN ('CANCELAR_AGENDAMENTO'))
);
