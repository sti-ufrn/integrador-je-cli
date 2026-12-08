# Integrador JE CLI

Ferramenta de linha de comando da STI/UFRN para validar e enviar dados de
estudantes ao Jornada do Estudante (JE) a partir de PostgreSQL ou MariaDB.

## Objetivo

O CLI inclui duas consultas de leitura para o SIGAA em PostgreSQL. A instituição
pode substituí-las para atender ao seu sistema acadêmico.
O CLI valida os cadastros e os vínculos, envia os estudantes antes das
matrículas e registra o resultado de cada lote para conferência.

- **Para operar o CLI**, consulte o [guia de uso com exemplos por comando](USAGE.md).
- **Para preparar as consultas**, consulte o [dicionário de dados](docs/data-dictionary.md).
- **Para compilar ou contribuir**, comece pelo [desenvolvimento local](#desenvolvimento-local).

## Primeiro uso

<!-- release:start -->
- [ZIP universal (Java instalado)](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip.sha256)
- [linux-arm64](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-linux-arm64-jre25.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-linux-arm64-jre25.zip.sha256)
- [linux-x64](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-linux-x64-jre25.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-linux-x64-jre25.zip.sha256)
- [macos-arm64](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-macos-arm64-jre25.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-macos-arm64-jre25.zip.sha256)
- [macos-x64](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-macos-x64-jre25.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-macos-x64-jre25.zip.sha256)
- [windows-x64](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-windows-x64-jre25.zip) · [SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0-windows-x64-jre25.zip.sha256)
<!-- release:end -->

O ZIP executável contém o wrapper, o JAR, o modelo de configuração e o guia
de uso em `README.md`. O download **Code → Download ZIP** contém os fontes
para [compilação local](#desenvolvimento-local).

No Windows, extraia o pacote e execute `.\integrador-je.cmd --version` no PowerShell.
Consulte o [primeiro uso](USAGE.md#primeiro-uso) para preparar o ambiente.

No Linux ou macOS, coloque o ZIP e o checksum da mesma versão em uma pasta
vazia. Em Linux com GNU coreutils, use `sha256sum -c` no primeiro comando.

```bash
shasum -a 256 -c integrador-je-cli-*.zip.sha256 &&
  unzip integrador-je-cli-*.zip &&
  cd integrador-je-cli &&
  ./integrador-je --version
```

### Configurar e simular a primeira carga

Copie o modelo de configuração uma vez e preencha a instituição e o acesso de
leitura ao banco. O modelo já aponta para as consultas do SIGAA da UFRN.
Confira se a seleção e os mapeamentos atendem à sua instituição. Para outra
origem, configure os caminhos dos seus dois SQLs. [Configuração e primeiro uso](USAGE.md#primeiro-uso).

```bash
test -e .env || (umask 077 && cp .env.example .env)
# Preencha o .env antes de validar e simular.
./integrador-je validate && ./integrador-je run --dry-run
```

## Stack Base

- Java 25 LTS.
- Spring Boot 4.1.2 e Spring Shell 4.0.3, em processo CLI sem servidor web.
- Maven 3.9.16 com Maven Wrapper (`mvnw`) versionado no projeto.
- Arquitetura Hexagonal e projeto Maven modular.
- Spring JDBC para leitura PostgreSQL ou MariaDB e RestClient para comunicação com o JE.
- Persistência de execuções em arquivos, com lock, snapshots e relatórios.
- Bash em Linux e macOS, inicializador CMD no Windows e Python 3 nos testes e no empacotamento.
- Docker Compose para os bancos locais de desenvolvimento e integração.

## Dependências Institucionais

- Uma fonte PostgreSQL ou MariaDB por execução, com credencial de leitura e uma consulta SQL por endpoint.
- Credenciais institucionais e acesso HTTPS ao ambiente JE configurado.
- Código de curso reconhecido pelo JE em cada matrícula.

Informe em `JE_BASE_URL` a origem HTTPS fornecida pelo Jornada para a instituição.
O CLI usa as seguintes rotas relativas a essa origem.

| Operação | Rota |
| --- | --- |
| Autenticação | `POST /api/recebimento/auth/login` |
| Estudantes | `POST /api/v1/recebimento/estudantes` |
| Matrículas | `POST /api/v1/recebimento/matriculas` |

A instituição deve validar o mapeamento das consultas, inclusive a
correspondência entre os códigos de curso do SIGAA e os reconhecidos pelo JE.
[Contrato e referências do Jornada](docs/business.md#alcance-das-referências-públicas).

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
e Gitleaks. Para testar o pacote em Linux ou macOS, instale também `unzip`.
Em Linux e macOS, o Maven Wrapper e os scripts de qualidade usam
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
O MariaDB desse Compose roda sem TLS. Para esse teste em loopback, use
`jdbc:mariadb://127.0.0.1:<porta>/fixture?sslMode=disable`. Para acessar
um banco institucional, use a URL e a configuração TLS fornecidas pelo DBA.

### Consultas e drivers JDBC

As consultas distribuídas selecionam estudantes de graduação regular do SIGAA
e seus vínculos em PostgreSQL. O guia descreve o recorte da UFRN e os pontos
a conferir antes do envio. [Consultas do SIGAA](USAGE.md#consultas-do-sigaa).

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
suítes conferem o JSON com uma cópia do contrato do MEC de 04/12/2026 que omite
o servidor de implantação e preserva as rotas e os esquemas. Também cobrem paralelismo,
rejeição de lotes, pausa por HTTP 429 e relatórios. [OpenAPI usado nos testes](integrador-je-cli/src/test/resources/mec-openapi.json).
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

O ZIP universal contém os inicializadores para Linux, macOS e Windows, o JAR,
o guia de uso, o modelo de configuração e os dois SQLs do SIGAA em
`queries/sigaa/`. Para empacotar
localmente e gerar uma variante a partir do mesmo JAR:

```bash
./scripts/build/bundle.sh
python3 scripts/build/distribution.py linux-x64
```

As variantes aceitas são `linux-x64`, `linux-arm64`, `macos-x64`,
`macos-arm64` e `windows-x64`. Os arquivos são gravados em `target/`, cada um
com seu checksum SHA-256. A [lista de runtimes](config/temurin-25.json) fixa a
versão do Eclipse Temurin, a origem e o SHA-256 por plataforma.

### Publicação pela STI

1. Em PRs e alterações em `develop` e `main`, o workflow [CI](.github/workflows/ci.yml)
   executa o QA com bancos locais e verifica a distribuição no Windows.
2. Para ensaiar sem publicar, escolha **Release → Run workflow** na branch
   institucional de desenvolvimento, release, hotfix ou produção. O ensaio
   testa as cinco plataformas e aceita `SNAPSHOT`. A análise de dependências
   usa o secret institucional `NVD_API_KEY` disponível para o repositório
   e o diretório temporário do runner.
3. Na branch `release/X.Y.Z`, ajuste a versão do POM raiz e as referências
   ao POM pai nos módulos, feche a entrada no changelog e prepare os links
   com `python3 scripts/publish.py prepare v1.0.0` (substitua pela versão).
   Após integrar por PR em `main`, a tag `vX.Y.Z` no commit integrado aciona o
   [workflow de release](.github/workflows/release.yml). O retorno das mudanças
   a `develop` segue o [Git Flow do projeto](CONTRIBUTING.md#git-flow-e-fechamento-de-versão).
4. O ensaio de release inclui o inventário CycloneDX do JAR no pacote base.
   O workflow monta os cinco ZIPs a partir desse pacote, confere cada um no
   sistema de destino e publica ZIPs, checksums e `bom.json`. Em caso de
   interrupção, a repetição do workflow recupera o pacote base do rascunho.
   A versão, o commit, os nomes e os hashes precisam corresponder.

Os jobs usam runners padrão e exigem que o repositório institucional seja
público. Os anexos ficam na GitHub Release. Os workflows dispensam tokens
pessoais e usam apenas dados fictícios nos testes. Proteja `main`, `develop`
e as tags `v*` nas regras do repositório. As verificações para contribuidores
estão no [guia de contribuição](CONTRIBUTING.md).

### Execução direta do JAR

O build gera `integrador-je-cli/target/integrador-je-cli-<versão>.jar`.
Para executar fora do repositório, copie o JAR e o modelo [.env.example](.env.example)
para o diretório de operação. Salve o JAR como `integrador-je-cli.jar`, nome
usado no pacote executável. Para usar o modelo do SIGAA, copie
[students.sql](queries/sigaa/students.sql) e [enrollments.sql](queries/sigaa/enrollments.sql)
para a subpasta `queries/sigaa/` ao lado do JAR. Prepare o `.env`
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
- [Histórico de mudanças por versão, no formato Keep a Changelog](CHANGELOG.md).
- [Política de versionamento SemVer e compatibilidade do CLI](CONTRIBUTING.md#versionamento-e-histórico-de-mudanças).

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
