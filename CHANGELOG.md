# Histórico de mudanças

Este arquivo registra as mudanças relevantes para quem usa, opera ou distribui
o Integrador JE CLI. O histórico segue o [Keep a Changelog 1.1.0](https://keepachangelog.com/pt-BR/1.1.0/)
e as versões seguem o [Versionamento Semântico 2.0.0](https://semver.org/lang/pt-BR/).

## [Unreleased]

### Adicionado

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
  acompanham o executável. A instituição pode configurar outra versão do
  driver para um desses bancos.
- **Validação e envio.** Simulação local, validação dos registros e envio à
  Jornada do Estudante em lotes de até 100 registros, começando pelos estudantes.
  Paralelismo e intervalo global configuráveis em `run` e `resume`.
  O padrão é sequencial. HTTP 429 pausa novos envios.
- **Rejeições e evidências.** O relatório identifica campo, motivo e posição
  quando a resposta permite localizar o erro. O lote rejeitado inteiro fica
  pendente. Cada resposta HTTP de erro no envio de um lote é guardada por tentativa,
  com acesso restrito. A equipe pode consultar cópias dos relatórios por grupo.
- **Atualizações e recuperação.** Cargas completas ou incrementais, registro de
  cortes e pendências. `resume` continua os lotes preparados após interrupções.
  Correções na origem entram em nova carga. Tentativas incertas permanecem no
  histórico e os relatórios permitem acompanhar a conferência em chamado externo.
- **CI e releases.** QA em PRs e validação das distribuições para Windows, Linux e macOS.
  O workflow de release publica ZIP universal, cinco variantes com Temurin 25, checksums e SBOM.
- **Distribuição.** JAR executável com Java 25, Maven Wrapper para construir a
  partir do código-fonte e documentação do contrato de dados. O guia de uso
  acompanha o ZIP como README e inclui cenários de diagnóstico, simulação, envio
  e recuperação com exemplos para cada comando.
- **Testes.** PostgreSQL e MariaDB com Docker Compose, massa fictícia compartilhada
  e serviço JE simulado. A homologação com o JE pode ser executada explicitamente
  por banco. O perfil de release acrescenta mutações, SBOM, licenças e
  análise de vulnerabilidades.

[Unreleased]: https://github.com/sti-ufrn/integrador-je-cli/commits/develop/
