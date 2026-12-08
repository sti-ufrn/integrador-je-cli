-- Identificadores 0 são fictícios, sem cadastro confirmado no JE.
-- Substituir por dados de cada vínculo na origem após confirmar os cadastros.
-- Curso/campus não são parâmetros globais da instituição.
SELECT
  '99732948078'::text AS "cpfEstudante",
  '0'::text AS "identificadorCurso",
  '0'::text AS "identificadorCampus",
  '202610290001'::text AS "identificadorMatricula",
  1::integer AS "turno",
  1::integer AS "formatoOferta",
  2::integer AS "situacaoVinculo",
  0::integer AS "resultadoHeteroidentificacao",
  0::integer AS "resultadoBiopsicossocial",
  DATE '2026-01-01' AS "dataMatricula",
  DATE '2026-10-01' AS "dataSituacaoVinculo";
