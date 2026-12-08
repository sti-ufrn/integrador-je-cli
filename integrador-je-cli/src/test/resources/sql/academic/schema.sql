CREATE TABLE students (
    cpf VARCHAR(128) PRIMARY KEY,
    civil_name VARCHAR(128) NOT NULL,
    social_name VARCHAR(128),
    mother_name VARCHAR(128),
    municipality_code VARCHAR(128),
    race_code integer NOT NULL,
    disability_code integer NOT NULL,
    birth_date date NOT NULL
);
CREATE TABLE enrollments (
    student_cpf VARCHAR(128) NOT NULL,
    course_code VARCHAR(128) NOT NULL,
    campus_code VARCHAR(128) NOT NULL,
    enrollment_id VARCHAR(128) PRIMARY KEY,
    shift_code integer NOT NULL,
    delivery_format integer NOT NULL,
    status_code integer NOT NULL,
    heteroidentification_result integer NOT NULL,
    biopsychosocial_result integer NOT NULL,
    enrollment_date date NOT NULL,
    status_date date NOT NULL,
    FOREIGN KEY (student_cpf) REFERENCES students(cpf)
);
