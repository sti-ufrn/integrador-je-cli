# Componentes de terceiros

Os scripts `mvnw` e `mvnw.cmd` são parte do Apache Maven Wrapper 3.3.4 e são
distribuídos sob a [Apache License 2.0](licenses/APACHE-2.0.txt). Os avisos
originais são reproduzidos em [licenses/maven-wrapper-NOTICE.txt](licenses/maven-wrapper-NOTICE.txt).
O script `mvnw` foi adaptado para coordenar o acesso aos artefatos locais de build.

O PostgreSQL JDBC Driver é distribuído sob BSD-2-Clause; seu aviso está em
[licenses/POSTGRESQL-JDBC.txt](licenses/POSTGRESQL-JDBC.txt).

O JAR executável inclui o MariaDB Connector/J 4.0.0 sob LGPL-2.1-or-later;
o texto da licença está em [licenses/LGPL-2.1.txt](licenses/LGPL-2.1.txt).
O código-fonte correspondente está disponível no
[pacote oficial de fontes](https://repo.maven.apache.org/maven2/org/mariadb/jdbc/mariadb-java-client/4.0.0/mariadb-java-client-4.0.0-sources.jar)
e no [repositório do projeto](https://github.com/mariadb-corporation/mariadb-connector-j/tree/4.0.0).
É possível substituir o driver por uma cópia compatível por meio de `LOADER_PATH`
e da configuração da classe JDBC. [Consulta e substituição do driver](README.md#consultas-e-drivers-jdbc).
O Integrador JE CLI mantém
sua própria licença MIT; os direitos e as condições dos componentes permanecem aplicáveis.

O JSqlParser 5.4 é utilizado sob Apache License 2.0; o texto acompanha o projeto
em [licenses/APACHE-2.0.txt](licenses/APACHE-2.0.txt).

As demais dependências são identificadas nos POMs. O perfil de
release gera o SBOM e o relatório de licenças de runtime. As instruções de
build e qualidade acompanham o [código-fonte](https://github.com/sti-ufrn/integrador-je-cli).

## Java embarcado

Os ZIPs específicos de plataforma incluem Eclipse Temurin 25. A pasta
`jre-25/` contém as licenças e avisos da distribuição OpenJDK, incluindo
a GPLv2 com Classpath Exception onde aplicável. O arquivo `temurin.json`
de cada variante indica a versão, o binário, seu SHA-256 e o download do
código-fonte correspondente. O aplicativo continua licenciado sob MIT.
