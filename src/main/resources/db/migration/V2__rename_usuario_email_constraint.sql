-- Nome explícito para a constraint de e-mail único, permitindo identificá-la
-- de forma confiável no tratamento de exceções da aplicação.
ALTER TABLE usuario RENAME CONSTRAINT usuario_email_key TO uk_usuario_email;
