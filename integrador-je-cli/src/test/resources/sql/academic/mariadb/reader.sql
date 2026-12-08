CREATE USER 'fixture_reader'@'%' IDENTIFIED BY 'fixture';
GRANT SELECT ON fixture.students TO 'fixture_reader'@'%';
GRANT SELECT ON fixture.enrollments TO 'fixture_reader'@'%';
