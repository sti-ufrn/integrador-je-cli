# Histórico de mudanças

Este arquivo registra as mudanças relevantes para quem usa, opera ou distribui
o Integrador JE CLI. O histórico segue o [Keep a Changelog 1.1.0](https://keepachangelog.com/pt-BR/1.1.0/)
e as versões seguem o [Versionamento Semântico 2.0.0](https://semver.org/lang/pt-BR/).

## [Unreleased]

## [1.0.1] - 2026-12-08

### Corrigido

- A validação de nomes e a leitura de listas textuais de códigos de deficiência
  passaram a conferir cada componente separadamente. Os formatos aceitos e o
  tratamento de valores inválidos permanecem compatíveis com a v1.0.0.
- No Windows, o CLI usa o utilitário de permissões do próprio sistema ao criar
  o histórico, inclusive quando o caminho da instalação contém espaços. A pasta
  temporária usada ao salvar uma execução recebe um nome gerado localmente.

## [1.0.0] - 2026-12-08

### Adicionado

- **Instalação.** ZIP universal para quem já tem Java 25 ou superior e ZIPs
  com Java 25 incluído para Windows x64, Linux x64 e ARM64, e macOS Intel e
  Apple Silicon. Cada pacote contém o guia de uso. O checksum SHA-256
  permite conferir o download, e o inventário CycloneDX identifica as
  bibliotecas do JAR.
- **Origem dos dados.** O CLI inclui consultas de estudantes e matrículas
  para o SIGAA em PostgreSQL na pasta `queries/sigaa/`. A instituição pode
  configurar suas próprias consultas de leitura em PostgreSQL ou MariaDB.
  Os drivers acompanham o CLI. As consultas podem selecionar uma carga completa
  ou incremental e incluir uma referência interna para localizar pendências.
  [Contrato das consultas](docs/data-dictionary.md).
- **Diagnóstico e simulação.** `validate` confere a configuração e os arquivos
  SQL. `--test-conn` testa a conexão com o banco, a estrutura das consultas,
  o Swagger e o login no Jornada do Estudante. Com `run --dry-run`, a equipe
  valida os registros e os vínculos e consulta as pendências antes de enviar.
- **Envio ao MEC.** A instituição informa a origem HTTPS em `JE_BASE_URL`
  para autenticar e enviar. `run` envia até 100 registros por lote, primeiro os
  estudantes e depois as matrículas dos titulares aceitos na mesma execução.
  O padrão é um lote por vez, com paralelismo e intervalo configuráveis.
  Na carga completa em homologação do MEC, os registros válidos podem seguir
  mesmo quando outros apresentam erros locais. Se o MEC rejeitar um lote
  por um erro de validação reconhecido, os lotes independentes podem seguir.
- **Resultados e pendências.** `report` mostra o resultado por execução e lote
  em texto, Markdown ou JSON. O arquivo `pending.csv` identifica os registros
  para conferência na origem. Em erros de validação, o relatório indica o
  campo e o motivo informados pelo MEC e a posição do registro quando conhecida.
  O histórico guarda o status HTTP e o corpo da resposta de erro por tentativa
  em arquivo de acesso restrito.
- **Retomada.** Uma resposta HTTP 429 pausa novos envios. Após uma interrupção,
  `resume` continua com os lotes preparados que ainda podem ser enviados.
  Lotes sem confirmação ficam registrados para conferência. Para enviar
  dados corrigidos na origem, um novo `run` relê as consultas.
  [Regras de envio e retomada](docs/submission-and-reconciliation.md).

[Unreleased]: https://github.com/sti-ufrn/integrador-je-cli/compare/v1.0.1...develop
[1.0.1]: https://github.com/sti-ufrn/integrador-je-cli/compare/v1.0.0...v1.0.1
[1.0.0]: https://github.com/sti-ufrn/integrador-je-cli/releases/tag/v1.0.0
