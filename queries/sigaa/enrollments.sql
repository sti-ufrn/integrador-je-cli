-- SIGAA/UFRN em PostgreSQL. Confira os códigos de curso cadastrados no Jornada.
SELECT
    d.id_discente AS "__source_reference",
    LPAD(p.cpf_cnpj::TEXT, 11, '0') AS "cpfEstudante",
    LEFT(NULLIF(REGEXP_REPLACE(pc.codigo_inep, '\D', '', 'g'), ''), 8) AS "identificadorCurso",
    REGEXP_REPLACE(d.matricula::TEXT, '\D', '', 'g') AS "identificadorMatricula",
    CASE CAST(NULLIF(REGEXP_REPLACE(gmc.id_turno::TEXT, '\D', '', 'g'), '0') AS INT)
        WHEN 1755177130 THEN 0 -- Não se aplica
        WHEN 1 THEN 0 -- Turno Indefinido -> Não se aplica
        WHEN 9  THEN 1 -- Matutino
        WHEN 2  THEN 2 -- Vespertino
        WHEN 4  THEN 3 -- Noturno
        WHEN 3  THEN 4 -- Matutino e Vespertino -> Integral
        WHEN 6  THEN 4 -- Matutino e Noturno -> Integral
        WHEN 7  THEN 4 -- Vespertino e Noturno -> Integral
        WHEN 8  THEN 4 -- Matutino, Vespertino e Noturno -> Integral
    END AS "turno",
    CASE (
        SELECT ema.id_tipo_movimentacao_aluno
        FROM ensino.movimentacao_aluno AS ema
        INNER JOIN ensino.tipo_movimentacao_aluno AS etma
            ON(etma.id_tipo_movimentacao_aluno = ema.id_tipo_movimentacao_aluno)
        WHERE ema.id_discente = d.id_discente AND (etma.graduacao OR etma.todos)
        ORDER BY ema.data_ocorrencia DESC
        LIMIT 1
    )
        WHEN 101 THEN 3 -- Trancado -> Matrícula trancada
        WHEN 10  THEN 5 -- Transferido para outro curso na mesma IES
        WHEN 11  THEN 5 -- Transferido para outro curso na mesma IES
        WHEN 1 THEN 6 -- Concluído -> Formado
        WHEN 315 THEN 6 -- Formado/Integralizado -> Formado
        WHEN 3  THEN 7 -- Falecido
        WHEN 2  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 4  THEN 4 -- Transf. p/ Outra IES -> Desvinculado do curso
        WHEN 6  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 7  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 9  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 13  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 14  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 15  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 17  THEN 4 -- Jubilado -> Desvinculado do curso
        WHEN 18  THEN 4 -- Não Confirmação de Vínculo -> Desvinculado do curso
        WHEN 19  THEN 4 -- Abandono -> Desvinculado do curso
        WHEN 20  THEN 4 -- Abandono -> Desvinculado do curso
        WHEN 21  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 303  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 307  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 308  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 309  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 310  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 311  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 307  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 307  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 307  THEN 4 -- Cancelado -> Desvinculado do curso
        WHEN 307  THEN 4 -- Cancelado -> Desvinculado do curso
        ELSE 2 -- Ativo -> Cursando
    END AS "situacaoVinculo",
    0 AS "resultadoBiopsicossocial",
    d.data_cadastro::DATE AS "dataMatricula",
    COALESCE((SELECT ema.data_ocorrencia
     FROM ensino.movimentacao_aluno AS ema
     INNER JOIN ensino.tipo_movimentacao_aluno AS etma
        ON(etma.id_tipo_movimentacao_aluno = ema.id_tipo_movimentacao_aluno)
     WHERE ema.id_discente = d.id_discente AND (etma.graduacao OR etma.todos)
     ORDER BY ema.data_ocorrencia DESC
     LIMIT 1)::DATE, NOW()::DATE) AS "dataSituacaoVinculo"
FROM comum.pessoa AS p
INNER JOIN public.discente d
    ON(p.id_pessoa = d.id_pessoa)
LEFT JOIN graduacao.discente_graduacao AS dg
    ON(dg.id_discente_graduacao = d.id_discente)
LEFT JOIN graduacao.matriz_curricular AS gmc
    ON(dg.id_matriz_curricular = gmc.id_matriz_curricular)
LEFT JOIN public.curso AS pc
    ON(pc.id_curso = gmc.id_curso)
WHERE d.nivel = 'G'
AND d.tipo = 1 --- Regular
AND d.status NOT IN (-1, 2, 10, 11, 12, 13, 15)
AND p.cpf_cnpj BETWEEN 1 AND 99999999999
AND pc.codigo_inep IS NOT NULL
AND LENGTH(TRIM(REGEXP_REPLACE(pc.codigo_inep, '\D', '', 'g'))) >= 1
AND LENGTH(TRIM(REGEXP_REPLACE(pc.codigo_inep, '\D', '', 'g'))) < 9
AND d.matricula IS NOT NULL
AND LENGTH(TRIM(REGEXP_REPLACE(d.matricula::TEXT, '\D', '', 'g'))) < 25
AND gmc.id_turno IS NOT NULL
AND d.data_cadastro IS NOT NULL;
