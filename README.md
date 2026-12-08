# Integrador JE CLI

Ferramenta de linha de comando da STI/UFRN para validar e enviar dados de
estudantes ao Jornada do Estudante (JE) a partir de PostgreSQL ou MariaDB.

## Objetivo

A instituição fornece duas consultas de leitura sobre seu sistema acadêmico.
O CLI valida os cadastros e os vínculos, envia os estudantes antes das
matrículas e registra o resultado de cada lote para conferência.

- **Para operar o CLI**, consulte o [guia de uso com exemplos por comando](USAGE.md).
- **Para preparar as consultas**, consulte o [dicionário de dados](docs/data-dictionary.md).
- **Para compilar ou contribuir**, comece pelo [desenvolvimento local](#desenvolvimento-local).

## Primeiro uso

<!-- release:start -->
A versão em preparação é **1.0.0-SNAPSHOT**, na branch `develop`.
O ZIP e o checksum estarão disponíveis na [página de releases](https://github.com/sti-ufrn/integrador-je-cli/releases).
<!--
[Baixar o Integrador JE CLI v1.0.0](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip) · [Checksum SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip.sha256)
-->
<!-- release:end -->

O ZIP executável contém o wrapper, o JAR, o modelo de configuração e o guia
de uso em `README.md`. O download **Code → Download ZIP** contém os fontes
para [compilação local](#desenvolvimento-local).

No Linux ou macOS, coloque o ZIP e o checksum da mesma versão em uma pasta
vazia. Em Linux com GNU coreutils, use `sha256sum -c` no primeiro comando.

```bash
shasum -a 256 -c integrador-je-cli-*.zip.sha256 &&
  unzip integrador-je-cli-*.zip &&
  cd integrador-je-cli &&
  ./integrador-je --version
```

### Configurar e simular a primeira carga

Use Java 25 e Bash. Copie o modelo de configuração uma vez, configure sua
instituição e o acesso de leitura ao banco e forneça os dois SQLs. Os comandos
abaixo validam a configuração e simulam a carga. O envio exige uma chamada
separada a `run`. [Configuração e primeiro uso](USAGE.md#primeiro-uso).

```bash
test -e .env || (umask 077 && cp .env.example .env)
mkdir -p queries
# Preencha o .env e coloque as duas consultas nos caminhos configurados.
./integrador-je validate && ./integrador-je run --dry-run
```

## Stack Base

- Java 25 LTS.
- Spring Boot 4.1.2 e Spring Shell 4.0.3, em processo CLI sem servidor web.
- Maven 3.9.16 com Maven Wrapper (`mvnw`) versionado no projeto.
- Arquitetura Hexagonal e projeto Maven modular.
- Spring JDBC para leitura PostgreSQL ou MariaDB e RestClient para comunicação com o JE.
- Persistência de execuções em arquivos, com lock, snapshots e relatórios.
- Bash nos pontos de entrada; Python 3 nos testes e nas verificações de qualidade.
- Docker Compose para os bancos locais de desenvolvimento e integração.

## Dependências Institucionais

- Uma fonte PostgreSQL ou MariaDB por execução, com credencial de leitura e uma consulta SQL por endpoint.
- Credenciais institucionais e acesso HTTPS ao ambiente JE configurado.
- Código de curso reconhecido pelo JE em cada matrícula.

O CLI usa as seguintes rotas na origem HTTPS configurada em `JE_BASE_URL`.

| Operação | Rota |
| --- | --- |
| Autenticação | `/api/recebimento/auth/login` |
| Estudantes | `/api/v1/recebimento/estudantes` |
| Matrículas | `/api/v1/recebimento/matriculas` |

O contrato OpenAPI do MEC
publica as duas rotas de dados. A rota de login segue as instruções de credenciamento do Jornada.
A instituição deve construir e validar suas consultas. Não se presume equivalência
automática entre códigos INEP do SIGAA e identificadores e-MEC.

## Autenticação e Configuração

Configure o acesso da instituição, as duas consultas e o estado a partir do
[modelo de ambiente](.env.example). O guia explica quais valores são necessários
para simular, autenticar e enviar, os valores padrão e como usar um driver
externo. [Configuração do CLI](USAGE.md#primeiro-uso) ·
[Consultas e drivers JDBC](USAGE.md#consultas-e-drivers-jdbc).

Para suporte de uso, consulte o [guia de diagnóstico](USAGE.md#testar-as-conexões).
Para comunicar um defeito, use uma reprodução com dados fictícios. Assuntos de
segurança têm um canal institucional próprio. [Como contribuir](CONTRIBUTING.md) ·
[Política de segurança](SECURITY.md).

## Desenvolvimento Local

Para compilar em Linux ou macOS, use JDK 25, Bash e Python 3. O Maven Wrapper
baixa o Maven e as dependências na primeira construção.

```bash
git clone --branch develop https://github.com/sti-ufrn/integrador-je-cli.git
cd integrador-je-cli
./scripts/build/package.sh
./integrador-je --version
```

Com o ZIP de código-fonte, execute os dois últimos comandos na pasta extraída.
O build roda `./mvnw clean package`. O wrapper de execução aceita um único JAR,
ao seu lado ou em `integrador-je-cli/target/`. Para configurar a instalação,
siga o [primeiro uso](USAGE.md#primeiro-uso).

Para integração e qualidade, instale Docker com Compose, Git, Python 3.9+
e Gitleaks. Em Linux e macOS, o Maven Wrapper e os scripts de qualidade usam
uma trava por checkout. O código 75 indica outro build em andamento.

### Bancos locais com Docker Compose

Os arquivos [compose.postgresql.yml](compose.postgresql.yml) e
[compose.mariadb.yml](compose.mariadb.yml) iniciam bancos genéricos para
desenvolvimento local e testes. Cada banco tem seu próprio projeto e volume e
aceita conexões em `127.0.0.1`. O comando `port` mostra a porta local atribuída
pelo Docker. Use-a na URL JDBC para conectar o CLI ao banco escolhido.
Os comandos usam apenas a configuração do Compose. O `.env` fica reservado ao CLI.

| Operação | PostgreSQL | MariaDB |
| --- | --- | --- |
| Iniciar e aguardar o banco | `docker compose --env-file /dev/null -f compose.postgresql.yml up -d --wait` | `docker compose --env-file /dev/null -f compose.mariadb.yml up -d --wait` |
| Consultar endereço e porta | `docker compose --env-file /dev/null -f compose.postgresql.yml port postgresql 5432` | `docker compose --env-file /dev/null -f compose.mariadb.yml port mariadb 3306` |
| Parar e preservar os dados | `docker compose --env-file /dev/null -f compose.postgresql.yml stop` | `docker compose --env-file /dev/null -f compose.mariadb.yml stop` |

Na primeira inicialização, ambos criam o banco local `fixture`. Subir o Compose
inicia apenas o banco. Os [testes de integração](#build-testes-e-qualidade) e
a [homologação](#homologação-com-o-je) criam instâncias temporárias e carregam os dados necessários.

### Consultas e drivers JDBC

As verificações locais de cada registro estão no
[validador do CLI](integrador-je-domain/src/main/java/br/ufrn/sti/je/domain/validation/RecordValidator.java).

Os nomes das colunas, os formatos e os valores aceitos estão no
[dicionário de estudantes e matrículas](docs/data-dictionary.md).
As consultas usadas nos testes mostram como selecionar estudantes em
[PostgreSQL](integrador-je-cli/src/test/resources/sql/academic/postgresql/students-mec.sql) e
[MariaDB](integrador-je-cli/src/test/resources/sql/academic/mariadb/students-mec.sql).
A [consulta de matrículas](integrador-je-cli/src/test/resources/sql/academic/enrollments-mec.sql)
serve aos dois bancos. Elas usam o esquema fictício dos testes. Adapte a seleção,
as datas e os identificadores ao sistema acadêmico da sua instituição. O
[guia de uso](USAGE.md#consultas-e-drivers-jdbc) descreve os drivers externos e os
parâmetros da carga incremental.

## Build, Testes e Qualidade

| Comando na raiz | Finalidade |
| --- | --- |
| `./scripts/build/package.sh` | Gerar o JAR e executar os testes da fase de empacotamento. |
| `./scripts/build/bundle.sh` | Gerar e testar o ZIP executável e calcular o checksum SHA-256. |
| `./scripts/test/standard.sh` | Executar os testes Java e Python, as integrações com os dois bancos, os testes do JAR, a análise estática, a cobertura e a varredura de segredos. |
| `./scripts/test/postgresql.sh` | Executar as suítes de integração com PostgreSQL. |
| `./scripts/test/mariadb.sh` | Executar as suítes de integração com MariaDB. |
| `./scripts/test/release.sh` | Verificar também mutações (PIT), inventário de componentes (SBOM), licenças e vulnerabilidades. |

As duas suítes carregam a [mesma massa fictícia](integrador-je-cli/src/test/resources/sql/academic/seed.sql)
em bancos temporários e enviam a um serviço HTTPS local. O cenário de referência
usa 105 estudantes e 105 matrículas, em lotes de 100 e 5 por endpoint. As
suítes conferem o JSON com o [OpenAPI do MEC arquivado em 04/12/2026](integrador-je-cli/src/test/resources/mec-openapi.json)
e cobrem paralelismo, rejeição de lotes, pausa por HTTP 429 e relatórios.
Os bancos temporários e respectivos volumes são removidos ao final.

Execute os perfis `standard` e `release` em um clone com histórico de `develop`
(local ou `origin/develop`). O perfil padrão executa os testes dos scripts,
`./mvnw clean verify` e Gitleaks. O Maven verifica formatação, arquitetura,
análise estática e cobertura e testa o JAR com heap de 128 MiB, inclusive com
um driver JDBC externo. Os relatórios ficam em `target/` nos módulos e o
resultado do verificador em `.quality/runs/<execução>/summary.json`.
[Limites de qualidade](.quality/policy.json).

No fechamento de uma versão, o perfil `release` usa o OWASP Dependency-Check para
conferir as dependências com a base de vulnerabilidades da NVD. Na STI, o cache
compartilhado fica em `.analysis-cache/dependency-check/` na pasta base dos projetos.
Para reutilizá-lo, substitua `/caminho/base` pelo caminho absoluto da base local.

```bash
MAVEN_ARGS='-DdataDirectory=/caminho/base/.analysis-cache/dependency-check' ./scripts/test/release.sh
```

### Homologação com o JE

**Este teste transmite a massa fictícia para a API real de homologação do MEC.**
Para testes locais com o JE simulado, use o perfil `standard` ou o script do
banco na tabela anterior. Para um ensaio autorizado no MEC, gere o JAR e
configure instituição, URL e credenciais. Escolha um banco por chamada.

```bash
banco=postgresql  # ou mariadb
./scripts/test/homologation.sh "$banco"
```

O script simula a carga, exige os quatro lotes esperados e confere a URL e o
ambiente antes de transmitir. O MEC precisa reconhecer o curso para a IES.
Consulte o resultado em `.state/test-homologation/<banco>/runs/<uuid>/`.
Uma nova chamada pode reenviar a mesma massa.

## Operação e Persistência

| Situação | Procedimento |
| --- | --- |
| Conferir o banco, o Swagger, o login e os SQLs | [Diagnosticar as conexões](USAGE.md#testar-as-conexões) |
| Simular ou enviar os dados autorizados | [Simular e enviar uma carga](USAGE.md#simular-e-enviar-uma-carga) |
| Entender pendências e localizar o registro na origem | [Consultar os relatórios](USAGE.md#consultar-os-relatórios) |
| Retomar uma interrupção ou preparar o reenvio de correções | [Escolher como prosseguir](USAGE.md#recuperar-uma-execução) |

## Política de Bibliotecas

O perfil de release gera o inventário CycloneDX em `target/bom.json` e confere
o nome e o SHA-256 de cada biblioteca em `BOOT-INF/lib/` do JAR executável, incluindo
os módulos do projeto e as ferramentas do Spring Boot. A conferência das
licenças usa a lista de
[scripts/quality/licenses.py](scripts/quality/licenses.py). Dependências sem
identificação de licença ou fora dessa lista exigem revisão; os resultados ficam
em `target/security/licenses.json`.

## Empacotamento

Para distribuir o CLI, execute `./scripts/build/bundle.sh`. Além das ferramentas
de compilação, o empacotamento usa `zip`, `unzip` e `sha256sum` ou `shasum`.
O script executa `package.sh` e gera `target/integrador-je-cli-<versão>.zip` e
o respectivo `.zip.sha256`. O README do pacote é uma cópia integral do [guia de uso](USAGE.md).
O ZIP inclui o modelo de configuração e a pasta vazia `queries/`.

O ensaio de release usa `bundle.sh --from-build` para empacotar o mesmo JAR
conferido no SBOM. O script extrai o ZIP, compara o JAR com o original e testa
o wrapper com uma configuração fictícia e duas consultas locais.

### Publicação pela STI

1. Na preparação da versão, defina a versão estável nos POMs e execute
   `./scripts/publish.py --prepare`. Inclua no fechamento da versão os links
   que o comando gravou em *Primeiro uso*.
2. Após o fechamento, use um checkout limpo no mesmo commit de `main` e da
   tag publicada no GitHub. Use o GitHub CLI (`gh`) autenticado com permissão
   de escrita no repositório e as ferramentas do [ensaio de release](#build-testes-e-qualidade).
3. Para **publicar** a release, informe a tag e o caminho do cache compartilhado
   da NVD. Exporte `NVD_API_KEY` no ambiente se usar a chave institucional.

```bash
MAVEN_ARGS='-DdataDirectory=/caminho/base/.analysis-cache/dependency-check' ./scripts/publish.py v1.0.0
```

O comando bloqueia versões `SNAPSHOT`, confere os links e executa o ensaio.
Guarda o par aprovado e seus hashes em `.quality/state/publications/<tag>/<commit>/`,
fora do Git. Publica o rascunho após conferir o SHA-256 dos dois anexos no GitHub.
Se o envio parar, repita o comando no mesmo checkout. Ele reutiliza o pacote
aprovado e envia apenas os anexos ausentes. Se houver divergência, confira
o rascunho e a cópia local antes de tentar novamente.

### Execução direta do JAR

O build gera `integrador-je-cli/target/integrador-je-cli-<versão>.jar`.
Para executar fora do repositório, copie o JAR e o modelo [.env.example](.env.example)
para o diretório de operação. Salve o JAR como `integrador-je-cli.jar`, nome
usado no pacote executável. Prepare o `.env` e as duas consultas
conforme a [configuração da primeira carga](#configurar-e-simular-a-primeira-carga).
O JAR usa Java 25 e lê o `.env` e os caminhos relativos a partir do diretório atual.

```bash
java -jar integrador-je-cli.jar --version
java -jar integrador-je-cli.jar validate
java -jar integrador-je-cli.jar run --dry-run
```

## Documentação

- [Guia de uso do CLI, com exemplos por comando](USAGE.md).
- [Visão geral da integração e responsabilidades da instituição](docs/business.md).
- [Dicionário de estudantes e matrículas](docs/data-dictionary.md).
- [Envio, correção e conciliação de lotes](docs/submission-and-reconciliation.md).
- [Histórico de mudanças](CHANGELOG.md).

Para participar do desenvolvimento, consulte o [guia de contribuição](CONTRIBUTING.md)
e o [código de conduta](CODE_OF_CONDUCT.md). Para relatar vulnerabilidades,
use o canal indicado na [política de segurança](SECURITY.md).

## Licença

O Integrador JE CLI é disponibilizado sob a [licença MIT](LICENSE). Os scripts do
Maven Wrapper e as bibliotecas utilizadas possuem licenças próprias, descritas nos
[avisos de terceiros](THIRD_PARTY_NOTICES.md).

## Autoria

- **Raphael Juliano de Medeiros** — concepção, arquitetura e desenvolvimento.
  - Contato: [dev-ufrn@byraphaelmedeiros.com](mailto:dev-ufrn@byraphaelmedeiros.com)
  - Site: [byraphaelmedeiros.com](https://byraphaelmedeiros.com)

## Instituição responsável

**Universidade Federal do Rio Grande do Norte — UFRN**

**Unidade:** Superintendência de Tecnologia da Informação — STI

**Site:** [sti.ufrn.br](https://sti.ufrn.br/)
