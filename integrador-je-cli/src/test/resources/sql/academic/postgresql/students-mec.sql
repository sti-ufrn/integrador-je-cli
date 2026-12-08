-- Consulta sobre massa fictícia local.
SELECT cpf AS "cpfEstudante", civil_name AS "nomeCivilEstudante",
       social_name AS "nomeSocialEstudante", mother_name AS "nomeMae",
       municipality_code AS "municipioResidenciaEstudante", race_code AS "racaCor",
       1 AS "sexo",
       ARRAY[disability_code] AS "tiposDeficiencia",
       '2026-10-29T09:00:00-03:00'::timestamptz AS "dataAtualizacaoCadastro",
       birth_date AS "dataNascimentoEstudante"
FROM students
ORDER BY cpf;
