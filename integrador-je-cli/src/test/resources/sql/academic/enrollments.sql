-- Curso e campus pertencem a cada linha da origem; não são parâmetros globais.
SELECT student_cpf AS "cpfEstudante", course_code AS "identificadorCurso",
       campus_code AS "identificadorCampus", enrollment_id AS "identificadorMatricula",
       shift_code AS "turno", delivery_format AS "formatoOferta", status_code AS "situacaoVinculo",
       heteroidentification_result AS "resultadoHeteroidentificacao",
       biopsychosocial_result AS "resultadoBiopsicossocial", enrollment_date AS "dataMatricula",
       status_date AS "dataSituacaoVinculo"
FROM enrollments
ORDER BY student_cpf, enrollment_id;
