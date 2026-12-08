-- SIGAA/UFRN em PostgreSQL. Revise o uso dos nomes civil e social na sua instalação.
SELECT DISTINCT ON(LPAD(p.cpf_cnpj::TEXT, 11, '0'))
    p.id_pessoa AS "__source_reference",
    LPAD(p.cpf_cnpj::TEXT, 11, '0') AS "cpfEstudante",
    UPPER(TRIM(LEFT(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_ascii), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')), 60))) AS "nomeCivilEstudante",
    CASE
        WHEN p.nome_oficial IS NOT NULL
             AND p.nome_oficial !~ '\.'
             AND LENGTH(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_oficial), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g'))) >= 3
             AND TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_oficial), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')) ~ '^[a-zA-Z''-]+(\s+[a-zA-Z''-]+)+$'
        THEN UPPER(TRIM(LEFT(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_oficial), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')), 60)))
        ELSE NULL
    END AS "nomeSocialEstudante",
    CASE
        WHEN p.nome_mae IS NOT NULL
             AND p.nome_mae !~ '\.'
             AND LENGTH(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_mae), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g'))) >= 3
             AND TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_mae), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')) ~ '^[a-zA-Z''-]+(\s+[a-zA-Z''-]+)+$'
        THEN UPPER(TRIM(LEFT(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_mae), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')), 60)))
        ELSE NULL
    END AS "nomeMae",
    CASE
        WHEN BTRIM(m.codigo) ~ '^[1-9][0-9]{6}$' THEN NULLIF(BTRIM(m.codigo), '1000000')
        ELSE NULL
    END AS "municipioResidenciaEstudante",
    -- Correspondência entre os códigos de raça/cor do SIGAA e os do Jornada.
    CASE p.id_raca
        WHEN -1 THEN 0 -- Não declarada
        WHEN 5  THEN 1 -- Branca
        WHEN 1  THEN 2 -- Preta
        WHEN 4  THEN 3 -- Amarela
        WHEN 2  THEN 4 -- Parda
        WHEN 3  THEN 5 -- Indígena
    END AS "racaCor",
    CASE p.sexo
        WHEN 'M' THEN 0
        WHEN 'F' THEN 1
    END AS "sexo",
    -- Fuso da origem usado na UFRN. Datas ausentes continuam nulas.
    p.ultima_atualizacao AT TIME ZONE 'America/Fortaleza' AS "dataAtualizacaoCadastro",
    ARRAY[CASE p.id_tipo_necessidade_especial
        WHEN 999       THEN 0  -- Não declarada
        WHEN 2         THEN 2  -- Baixa visão
        WHEN 104465551 THEN 3  -- Cegueira
        WHEN 140883909 THEN 4  -- Visão monocular
        WHEN 1         THEN 5  -- Deficiência auditiva
        WHEN 3         THEN 6  -- Deficiência física
        WHEN 5         THEN 7  -- Deficiência intelectual
        WHEN 103294581 THEN 8  -- Surdez
        WHEN 104465583 THEN 9  -- Surdocegueira
        WHEN 4         THEN 10 -- Deficiência múltipla
        WHEN 6         THEN 11 -- TEA
        WHEN 7         THEN 12 -- Altas habilidades ou superdotação
        ELSE 1 -- Define como 'Não se aplica' quando não corresponder a um dos valores acima.
    END] AS "tiposDeficiencia",
    TO_CHAR(p.data_nascimento, 'YYYY-MM-DD') AS "dataNascimentoEstudante"
FROM comum.pessoa AS p
INNER JOIN public.discente AS d
    ON(p.id_pessoa = d.id_pessoa)
LEFT JOIN comum.endereco AS res
    ON(res.id_endereco = p.id_endereco_residencial)
LEFT JOIN comum.municipio AS m
    ON(m.id_municipio = res.id_municipio)
WHERE d.nivel = 'G'
AND d.tipo = 1 --- Regular
AND d.status NOT IN (-1, 2, 10, 11, 12, 13, 15) --- Exclui: DESCONHECIDO (-1), CADASTRADO (2), EXCLUÍDO/NÃO CADASTRADO (10), EM HOMOLOGAÇÃO (11), DEFENDIDO (12), PENDENTE DE CADASTRO (13), PRÉ-CADASTRADO (15)
AND p.cpf_cnpj BETWEEN 1 AND 99999999999
AND p.nome_ascii IS NOT NULL
AND p.nome_ascii !~ '\.'
AND LENGTH(TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_ascii), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g'))) >= 3
AND TRIM(REGEXP_REPLACE(REGEXP_REPLACE(SEM_ACENTO(p.nome_ascii), '[^a-zA-Z'' -]', '', 'g'), '\s+', ' ', 'g')) ~ '^[a-zA-Z''-]+(\s+[a-zA-Z''-]+)+$'
AND p.id_raca IN (-1, 1, 2, 3, 4, 5) -- Códigos contemplados pela correspondência acima.
AND p.data_nascimento BETWEEN (CURRENT_DATE - INTERVAL '130 years')::DATE AND CURRENT_DATE;
