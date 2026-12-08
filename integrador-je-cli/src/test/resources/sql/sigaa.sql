-- Esquema mínimo fictício para executar as duas consultas distribuídas em PostgreSQL.
CREATE SCHEMA comum;
CREATE SCHEMA graduacao;
CREATE SCHEMA ensino;
CREATE FUNCTION public.sem_acento(text) RETURNS text
    LANGUAGE sql IMMUTABLE AS 'SELECT translate($1, ''çí'', ''ci'')';

CREATE TABLE comum.pessoa (
    id_pessoa integer, cpf_cnpj bigint, nome_ascii text, nome_oficial text, nome_mae text,
    id_endereco_residencial integer, id_raca integer, sexo text, ultima_atualizacao timestamp,
    id_tipo_necessidade_especial integer, data_nascimento date
);
CREATE TABLE comum.endereco (id_endereco integer, id_municipio integer);
CREATE TABLE comum.municipio (id_municipio integer, codigo text);
CREATE TABLE public.discente (
    id_discente integer, id_pessoa integer, nivel text, tipo integer, status integer,
    matricula bigint, data_cadastro date
);
CREATE TABLE graduacao.discente_graduacao (id_discente_graduacao integer, id_matriz_curricular integer);
CREATE TABLE graduacao.matriz_curricular (id_matriz_curricular integer, id_curso integer, id_turno integer);
CREATE TABLE public.curso (id_curso integer, codigo_inep text);
CREATE TABLE ensino.movimentacao_aluno (id_discente integer, id_tipo_movimentacao_aluno integer, data_ocorrencia date);
CREATE TABLE ensino.tipo_movimentacao_aluno (id_tipo_movimentacao_aluno integer, graduacao boolean, todos boolean);

INSERT INTO comum.pessoa VALUES
    (1, 99732948078, 'Pessoa Fictícia', NULL, NULL, 1, 5, 'F', '2024-06-15 12:00:00', 999, '2000-01-01');
INSERT INTO comum.endereco VALUES (1, 1);
INSERT INTO comum.municipio VALUES (1, '1000000');
INSERT INTO public.discente VALUES
    (1, 1, 'G', 1, 1, 1001, '2024-01-01'), (2, 1, 'G', 1, 1, 1002, '2024-01-01');
INSERT INTO graduacao.discente_graduacao VALUES (1, 1), (2, 1);
INSERT INTO graduacao.matriz_curricular VALUES (1, 1, 9);
INSERT INTO public.curso VALUES (1, '12345');
