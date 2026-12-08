CREATE USER fixture_reader WITH PASSWORD 'fixture';
GRANT SELECT ON students, enrollments TO fixture_reader;
