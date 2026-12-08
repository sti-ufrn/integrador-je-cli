# Histórico de mudanças

## [Unreleased]

A primeira versão pública está em preparação como `1.0.0-SNAPSHOT`.

- **Contrato de homologação do MEC.** A API v1 segue as regras da documentação v5.
  O CLI exige sexo e atualização cadastral válida, aceita nomes completos de
  até 100 caracteres e confere os caracteres do identificador de matrícula.
  O relatório resume erros locais por campo e estudantes com pendências.
  Os relatórios antigos continuam legíveis, e a retomada
  de lotes de outro contrato é bloqueada.
- **Diagnóstico.** `--test-conn` verifica o login na API separadamente do
  Swagger, da conexão JDBC e dos SQLs. A ajuda e o `--about` funcionam sem
  ler a configuração ou acessar a rede.
- **Origem acadêmica.** Leitura em snapshot de PostgreSQL ou MariaDB, com uma
  consulta de estudantes e outra de matrículas. Os drivers dos dois bancos
  acompanham o executável. A instituição pode configurar um driver JDBC externo.
- **Validação e envio.** Simulação local, validação dos registros e envio à
  Jornada do Estudante em lotes de até 100 registros, começando pelos estudantes.
  Paralelismo e intervalo global configuráveis em `run` e `resume`.
  O padrão é sequencial. HTTP 429 pausa novos envios.
- **Rejeições e evidências.** O relatório identifica campo, motivo e posição
  quando a resposta permite localizar o erro. O lote rejeitado inteiro fica
  pendente. Cada resposta de erro é guardada separadamente por tentativa,
  com acesso restrito. A equipe pode consultar cópias dos relatórios por grupo.
- **Atualizações e recuperação.** Cargas completas ou incrementais, registro de
  cortes e pendências, retomada por execução e conciliação de lotes com
  resultado incerto. Relatórios disponíveis em texto, Markdown e JSON.
  A ajuda avançada reúne `resolve` e `close`.
- **Distribuição.** JAR executável com Java 25, Maven Wrapper para construir a
  partir do código-fonte e documentação do contrato de dados, configuração e operação.
- **Testes.** PostgreSQL e MariaDB com Docker Compose, massa fictícia compartilhada
  e serviço JE simulado. A homologação com o JE pode ser executada explicitamente
  por banco. O perfil de release acrescenta mutações, SBOM, licenças e
  análise de vulnerabilidades.
