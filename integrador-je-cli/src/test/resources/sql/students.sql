-- Dados inteiramente fictícios, exclusivos para ensaio em homologação.
SELECT
  '99732948078'::text AS "cpfEstudante",
  'Pessoa Fictícia Integrador'::text AS "nomeCivilEstudante",
  NULL::text AS "nomeSocialEstudante",
  NULL::text AS "nomeMae",
  NULL::text AS "municipioResidenciaEstudante",
  0::integer AS "racaCor",
  ARRAY[0]::integer[] AS "tiposDeficiencia",
  '2026-10-29T12:00:00Z'::text AS "dataAtualizacaoOrigem",
  DATE '2000-01-01' AS "dataNascimentoEstudante";
