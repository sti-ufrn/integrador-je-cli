-- Matrículas fictícias para o contrato do MEC.
SELECT
  '99732948078'::text AS "cpfEstudante",
  '0'::text AS "identificadorCurso",
  '202610290001'::text AS "identificadorMatricula",
  1::integer AS "turno",
  2::integer AS "situacaoVinculo",
  0::integer AS "resultadoBiopsicossocial",
  DATE '2026-01-01' AS "dataMatricula",
  DATE '2026-10-01' AS "dataSituacaoVinculo";
