-- Matrículas fictícias para o contrato do MEC.
SELECT student_cpf AS "cpfEstudante", course_code AS "identificadorCurso",
       enrollment_id AS "identificadorMatricula",
       shift_code AS "turno", status_code AS "situacaoVinculo",
       biopsychosocial_result AS "resultadoBiopsicossocial", enrollment_date AS "dataMatricula",
       status_date AS "dataSituacaoVinculo"
FROM enrollments
ORDER BY student_cpf, enrollment_id;
