<!-- bundle:start -->
# INTEGRADOR JE CLI

Ferramenta institucional para extrair dados acadêmicos de uma fonte PostgreSQL ou MariaDB e
integrar estudantes e matrículas à Jornada do Estudante (JE), por meio de consultas
configuradas para cada endpoint.

A instituição define as duas consultas sobre seu sistema acadêmico. As regras
de seleção, envio e conciliação estão na [documentação de negócio](docs/business.md).

## Objetivo

Executar o fluxo:

```text
Fonte JDBC > Consultas por endpoint > Snapshot e validação > Estudantes > Matrículas > Relatório
```

Os lotes de estudantes são enviados antes dos lotes de matrículas; o JE exige que
o estudante esteja cadastrado para aceitar sua matrícula. A origem é acessada
somente para leitura; o estado operacional fica em arquivos locais.

## Primeiro uso

<!-- bundle:end -->
<!-- release:start -->
A versão em preparação é **1.0.0-SNAPSHOT**, na branch `develop`.
O ZIP e o checksum estarão disponíveis na [página de releases](https://github.com/sti-ufrn/integrador-je-cli/releases).
<!--
[Baixar o Integrador JE CLI v1.0.0](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip) · [Checksum SHA-256](https://github.com/sti-ufrn/integrador-je-cli/releases/download/v1.0.0/integrador-je-cli-1.0.0.zip.sha256)
-->
<!-- release:end -->

O pacote executável inclui o JAR e o comando `integrador-je`.
O botão **Code → Download ZIP** do GitHub entrega o código-fonte, que exige
[compilação local](#desenvolvimento-local). Para gerar o ZIP executável ou
usar o JAR diretamente, consulte [Empacotamento](#empacotamento).

Coloque o ZIP executável e o arquivo `.zip.sha256` da mesma versão em uma
pasta vazia. Confira o checksum antes de extrair. No Linux, use `sha256sum -c`
no lugar de `shasum -a 256 -c`.

```bash
shasum -a 256 -c integrador-je-cli-*.zip.sha256 &&
  unzip integrador-je-cli-*.zip &&
  cd integrador-je-cli
```

<!-- bundle:start -->
Em Linux ou macOS, use Bash e Java 25 LTS. O wrapper verifica a versão do Java
em `JAVA_HOME/bin/java`. Se `JAVA_HOME` estiver vazio, procura no `PATH` e
depois nas instalações do macOS ou em `/usr/lib/jvm` no Linux.
Se precisar instalar o Java, use o gerenciador de pacotes da sua instituição
ou uma distribuição do OpenJDK 25. Confira com `java -version`. Para selecionar
uma instalação específica, defina `JAVA_HOME` como a pasta que contém `bin/java`.

Na pasta extraída, confira a versão, a identificação do projeto e a ajuda.

```bash
./integrador-je --version
./integrador-je --about
./integrador-je --help
```

Se o extrator remover a permissão de execução, use `chmod +x integrador-je`.
O wrapper resolve o `.env`, as consultas e os demais caminhos relativos a partir
da própria pasta. As variáveis do ambiente têm precedência sobre o `.env`.

### Testar a conexão da máquina

```bash
./integrador-je --test-conn
```

**Cada execução com credenciais faz uma tentativa real de login.** Confira
`JE_BASE_URL` antes do teste. A v5 prevê inativação após cinco tentativas
incorretas. Em caso de recusa, verifique o acesso com o gestor antes de repetir.

O `--test-conn` abre uma sessão JDBC com as credenciais da origem e faz um
GET HTTPS em `/api/recebimento/swagger-ui/index.html` no destino `JE_BASE_URL`.
Todas as chamadas do CLI ao Jornada usam `User-Agent: integrador-je-cli/<versão>`,
com a versão do executável, inclusive no Swagger, no login e no envio de lotes.
O CLI faz um POST HTTPS em `/api/recebimento/auth/login` com `JE_USERNAME`
e `JE_PASSWORD` nos campos JSON `usuario` e `senha`. O login é independente
do Swagger, do banco e dos SQLs. Para confirmar, o CLI exige HTTP 200 e um
`accessToken` aceito pelo cliente. Exibe o status HTTP quando disponível e
descarta o token sem exibir credenciais nem o corpo da resposta. Se faltar
usuário ou senha, marca a autenticação como `NÃO TESTADA` e não faz o POST.

Se o banco responder, o CLI prepara cada SQL em uma transação de leitura,
confere os parâmetros e compara os nomes e os tipos JDBC das colunas com o contrato do
integrador. Isso funciona mesmo se o Swagger falhar ou um dos SQLs estiver
ausente. O diagnóstico não extrai nem envia registros acadêmicos. Para
verificar a leitura dos dados e validar os valores, use `run --dry-run`.

Confira em stderr os cinco resultados. A coluna de status mostra `OK`,
`AVISO`, `FALHA` ou `NÃO TESTADA`. Se o banco falhar, os SQLs não são testados.
O código de saída é 0 quando não há falhas, 2 para configuração ou SQL
inválido ou ausente e 4 para falha de comunicação ou acesso. O código 4 tem
prioridade. O limite é de 10 segundos para JDBC e Swagger em paralelo,
até 30 segundos para o login e mais 10 para os SQLs em paralelo.

Uma resposta HTTP confirma a comunicação com o host. Redirecionamentos e
respostas 404 ou 405 deixam o Swagger sem confirmação. Os demais erros HTTP
indicam falha no destino. A renderização do Swagger, o IP público de saída e
a autorização para enviar dados exigem verificações próprias.

- `--version` e `version` exibem apenas o nome e a versão do CLI, sem ler o
  `.env` nem testar conexões.
- A ajuda geral, a ajuda dos comandos e o `--about` exibem o cabeçalho
  institucional sem ler o `.env` nem acessar a rede.
- Nos indicadores do `--test-conn`, verde indica sucesso.
  Avisos e falhas aparecem em laranja (amarelo em terminais de 8 cores).
  `NÃO TESTADA` fica sem cor. O wrapper detecta se o diagnóstico
  vai para um terminal. Se executar o JAR diretamente, o diagnóstico em stderr
  usa texto simples. A saída redirecionada ou com `NO_COLOR=1` fica sem cores.
  `--test-conn` e `--skip-conn-check` são incompatíveis.
- O `run` confere JDBC e HTTPS antes da extração. O `run --dry-run` verifica
  apenas o banco. O `resume` verifica o destino e, nos ciclos incrementais, o banco.
- O `validate` verifica os arquivos localmente. Acrescente `--connect-source`
  para testar JDBC ou `--authenticate` para testar o login no Jornada.
  Os comandos `report`, `resolve` e `close` operam sobre o estado local.
- Acrescente `--skip-conn-check` para pular as verificações automáticas.
  Por exemplo, `./integrador-je run --skip-conn-check` tenta executar a carga
  com as regras de validação, autenticação e conciliação habituais.

### Configurar e simular a primeira carga

No diretório de operação, prepare o arquivo de configuração e a pasta das consultas.

```bash
test -e .env || (umask 077 && cp .env.example .env)
mkdir -p queries
```

1. Preencha `JE_INSTITUTION` com a sigla da sua instituição. Confira o ambiente
   e a URL do JE. Configure `SOURCE_JDBC_URL`, `SOURCE_USERNAME` e
   `SOURCE_PASSWORD` com a conexão e a conta de leitura do banco acadêmico.
2. Salve as consultas da instituição em `queries/students.sql` e
   `queries/enrollments.sql`, ou ajuste os dois caminhos no `.env`.
   Os campos de cada consulta estão no [dicionário de dados](docs/data-dictionary.md).
3. Execute `./integrador-je validate` para conferir a configuração e os arquivos SQL.
   Use `./integrador-je validate --connect-source` para testar a conexão com o banco.

### Uso diário

1. Execute `./integrador-je run --dry-run` e confira as contagens e ocorrências
   no relatório. Essa simulação consulta a origem e dispensa credenciais do JE.
   Se houver erros locais, o resumo mostra as ocorrências por campo, quantos
   estudantes distintos têm erros no cadastro e quantos têm pendências tanto
   em `sexo` quanto em `dataAtualizacaoCadastro`.
   Confira o arquivo privado `pending.csv` e encaminhe as correções à origem.
   Na homologação do MEC, a carga completa pode seguir com a parte válida.
   Para os demais destinos, corrija as ocorrências antes de enviar a carga completa.
2. Com o envio autorizado, configure `JE_USERNAME` e `JE_PASSWORD`, confira o destino e
   execute `./integrador-je run`. Use um `JE_STATE_DIR` próprio para cada
   combinação de instituição e ambiente. O envio faz uma nova leitura e validação
   da origem. Os dados podem ter mudado desde a simulação.

### Atualizar o pacote

Pause o agendador e aguarde o fim da execução atual. Faça backup da configuração,
das consultas e do diretório indicado em `JE_STATE_DIR`, inclusive se ele estiver
fora da instalação. Confira o checksum e extraia a nova versão em uma pasta vazia.
Copie o wrapper, o JAR, o modelo `.env.example`, os guias e as licenças para a
pasta de operação. Preserve o `.env`, as consultas e o estado existente.
Confira `./integrador-je --version` e `./integrador-je validate` antes de retomar
o agendamento.

O contrato local `mec-v1-doc-v5` combina as rotas e os tipos da API v1 do MEC
com as regras da documentação v5 de 30/11/2026. O comando `report`
continua a ler execuções anteriores. A retomada de lotes de outro contrato é
bloqueada, mesmo com `--skip-conn-check`. Antes de trocar de contrato, concilie
as pendências com a versão que as criou. Para uma nova carga, use um diretório
de estado separado e revise a seleção para evitar reenviar lotes já aceitos.

<!-- bundle:end -->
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
publica as duas rotas de dados. A autenticação segue o fluxo do piloto.
A instituição deve construir e validar suas consultas. Não se presume equivalência
automática entre códigos INEP do SIGAA e identificadores e-MEC.

## Autenticação e Configuração

A autenticação JE usa `usuario` e `senha`, recebe `accessToken` e envia o token
como Bearer nas chamadas de dados. O CLI mantém o token em memória e gerencia sua
validade; `JE_TOKEN_VALIDITY` aceita até três horas, respeitando uma expiração
anterior informada pelo JWT. `JE_BATCH_SIZE` configura lotes de até 100 registros.

As propriedades e os valores padrão da aplicação são declarados em
[application.properties](integrador-je-cli/src/main/resources/application.properties),
inclusive a conexão da origem em `spring.datasource.*`. Os valores locais e
as credenciais podem ser informados conforme [.env.example](.env.example).
Variáveis de ambiente têm precedência sobre o `.env`. Ao usar o wrapper, o
arquivo é lido da raiz do projeto como dados literais, sem expansão `${...}`
nem execução de comandos shell.

Use `JE_USERNAME` e `JE_PASSWORD` para as credenciais JE. Mantenha o `.env` local
com permissão 600, fora do controle de versão, e não substitua um arquivo já
preenchido pelo exemplo. Não passe senhas como argumentos do processo.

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
Siga então as instruções para [configurar e simular a primeira carga](#configurar-e-simular-a-primeira-carga).
Os testes de integração e
homologação usam Docker com Docker Compose. Os perfis de qualidade também usam
Git, Python 3.9 ou superior e Gitleaks. Para consultar os comandos disponíveis, execute `./integrador-je --help`.

O script de build executa `./mvnw clean package`, preservando os testes dessa fase.
No macOS e no Linux, builds pelo `./mvnw` e gates de qualidade compartilham uma
trava por checkout: uma segunda execução é recusada com código 75 até a primeira
terminar. Essa proteção requer Python 3 e não abrange Maven invocado diretamente,
compilações pela IDE ou o `mvnw.cmd` no Windows.
O wrapper aceita um único JAR, ao seu lado ou em `integrador-je-cli/target/`.
Nos comandos operacionais, informa o JAR e a versão do Java em stderr.
Preserva stdout para JSON e encaminha argumentos, sinais e código de saída ao CLI.

Os pontos de entrada podem ser chamados por caminho absoluto a partir de outro
diretório: resolvem os arquivos pela raiz do projeto.

Para testar a conexão do banco, use `./integrador-je validate --connect-source`.
Acrescente `--authenticate` para testar também a autenticação no JE.

As duas consultas são lidas em snapshot consistente e transação somente leitura
antes do primeiro envio. No MariaDB, a consistência
exige tabelas e mecanismos de armazenamento que suportem snapshot, como InnoDB.
Em ambos os bancos, a credencial deve ter somente os privilégios de leitura necessários.
O MariaDB Connector/J verifica TLS por padrão; configure certificados e o modo de
conexão conforme o ambiente institucional. Os testes locais usam uma instância fictícia.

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

### Campos das consultas

As verificações locais de cada registro estão no
[validador do CLI](integrador-je-domain/src/main/java/br/ufrn/sti/je/domain/validation/RecordValidator.java).

Os nomes das colunas, os formatos e os valores aceitos estão no
[dicionário de estudantes e matrículas](docs/data-dictionary.md).
As consultas usadas nos testes mostram como selecionar estudantes em
[PostgreSQL](integrador-je-cli/src/test/resources/sql/academic/postgresql/students-mec.sql) e
[MariaDB](integrador-je-cli/src/test/resources/sql/academic/mariadb/students-mec.sql).
A [consulta de matrículas](integrador-je-cli/src/test/resources/sql/academic/enrollments-mec.sql)
serve aos dois bancos. Elas usam o esquema fictício dos testes. Adapte a seleção,
as datas e os identificadores ao sistema acadêmico da sua instituição.

<!-- bundle:start -->
### Consultas e drivers JDBC

Preserve a grafia dos aliases com aspas duplas no PostgreSQL ou crases no
MariaDB. Inclua também as colunas opcionais, que podem retornar `NULL`.
Para `tiposDeficiencia`, a consulta pode retornar um array SQL no PostgreSQL
ou uma lista em texto JSON no MariaDB.
Retorne os nomes completos, sem truncar. O CLI aceita de 3 a 100 caracteres.
`sexo` é obrigatório e aceita apenas os inteiros 0 (masculino) e 1 (feminino).
Somente `nomeSocialEstudante`, `nomeMae` e `municipioResidenciaEstudante`
podem retornar `NULL`. O CLI omite esses valores do JSON e recusa `0000000`
como código de município.
Retorne a última atualização real em `dataAtualizacaoCadastro` como
`timestamptz` no PostgreSQL ou como texto ISO 8601 com segundos e fuso.
O CLI rejeita atualizações futuras ou anteriores ao nascimento e transmite
a data em UTC com milissegundos. Confira os limites de nomes e os caracteres
permitidos na matrícula no [dicionário de dados](docs/data-dictionary.md).

As URLs suportadas são `jdbc:postgresql:...` e `jdbc:mariadb:...`. O PostgreSQL JDBC
e o MariaDB Connector/J acompanham o executável. Para usar um driver externo compatível,
informe seu caminho ao carregador padrão do Spring Boot e sua classe à aplicação:

```bash
LOADER_PATH=/caminho/driver.jar SOURCE_DRIVER_CLASS_NAME=exemplo.Driver ./integrador-je validate --connect-source
```

`LOADER_PATH` deve estar no ambiente antes de iniciar o processo; não é carregado do
`.env`. A classe também pode ser configurada em `.env` ou em
`spring.datasource.driver-class-name`. Diretórios de bibliotecas também são aceitos.
Use somente drivers de origem confiável e confira suas licenças. Um driver externo
não acrescenta automaticamente suporte a outro banco ou dialeto: esta versão valida
PostgreSQL e MariaDB. As condições dos drivers distribuídos estão nos
[avisos de terceiros](THIRD_PARTY_NOTICES.md).
As consultas são verificadas antes da conexão: o parser aceita uma única consulta
SELECT ou WITH e pode rejeitar construções específicas que ainda não reconhece.

Opcionalmente, cada consulta pode retornar o alias `__source_reference` com uma
referência interna estável, não nula e única por consulta. Apenas retornar esse
alias, mesmo nas duas consultas, mantém a carga completa. A referência
é mantida legível nos arquivos de estado e relatórios e não é enviada ao JE. Não use
CPF, nome ou outras informações pessoais como referência. Proteja o diretório de
estado e os relatórios, pois a referência pode permitir identificar registros na origem.

Para executar ciclos incrementais, use os parâmetros nomeados de data e pendências
nas consultas e uma referência interna única por registro. Os cortes e as pendências
ficam no diretório persistente de estado; o comando `run` pode ser chamado sem
interação por um agendador. Os parâmetros abaixo permitem selecionar os registros de cada ciclo.

As consultas podem usar `:students_since`, `:enrollments_since`, `:current_cutoff`,
`:pending_student_ids` e `:pending_enrollment_ids`. As datas anteriores são nulas na
primeira carga; listas vazias são representadas por `NULL` em `IN`. Os IDs devem
ser comparados como texto e a consulta deve incluir pendências independentemente da
data. A consulta de estudantes também deve incluir os estudantes das matrículas
selecionadas. Use referências de origem únicas e não nulas por endpoint.

O corte vem do banco de origem. Uma transação iniciada antes do corte e confirmada
após o snapshot pode não ser capturada: a instituição deve validar datas, fuso,
cobertura das tabelas e concorrência antes de usar o incremento em produção.

Para acompanhar a execução em tempo real, use `--verbose` em `run`, `resume` ou
`validate`. O progresso mostra etapas, contagens, lotes, status HTTP e duração,
sem imprimir SQL, payloads, corpos de resposta, credenciais ou dados pessoais.
As mensagens vão para stderr; o relatório continua em stdout, inclusive em JSON:

```bash
./integrador-je run --verbose
./integrador-je run --dry-run --verbose --format json
./integrador-je validate --connect-source --authenticate --verbose
```

Um status HTTP é acompanhado da interpretação do resultado: aceito, rejeitado,
pendente ou incerto. Falhas sem resposta HTTP são identificadas explicitamente.
O modo detalhado não altera os envios, as regras de recuperação ou o código de saída.

<!-- bundle:end -->
## Build, Testes e Qualidade

| Comando na raiz | Finalidade |
| --- | --- |
| `./scripts/build/package.sh` | Gerar o JAR e executar os testes da fase de empacotamento. |
| `./scripts/build/bundle.sh` | Gerar e testar o ZIP executável e calcular o checksum SHA-256. |
| `./scripts/test/standard.sh` | Executar os testes Java e Python, as integrações com os dois bancos, os testes do JAR, a análise estática, a cobertura e a varredura de segredos. |
| `./scripts/test/postgresql.sh` | Executar as suítes de integração com PostgreSQL. |
| `./scripts/test/mariadb.sh` | Executar as suítes de integração com MariaDB. |
| `./scripts/test/release.sh` | Verificar também mutações (PIT), inventário de componentes (SBOM), licenças e vulnerabilidades. |

Cada suíte inicia o banco escolhido em um projeto Docker Compose temporário.
Ambas carregam a [mesma massa fictícia](integrador-je-cli/src/test/resources/sql/academic/seed.sql) com 105 estudantes e
105 matrículas. Um servidor HTTPS local simula o JE. O teste verifica a autenticação
e os quatro lotes recebidos em ordem, primeiro 100 e 5 estudantes, depois 100 e 5
matrículas. Compara os nomes e tipos no JSON enviado ao simulador com o
[OpenAPI do MEC de 04/12/2026](integrador-je-cli/src/test/resources/mec-openapi.json).
Outro cenário usa até dez lotes em paralelo e verifica as duas fases, a
rejeição com ou sem posição, as evidências privadas e a pausa por HTTP 429.
As consultas de teste terminadas em `-mec.sql` seguem esse contrato. As anteriores
servem para verificar a recusa de colunas incompatíveis. Os códigos de sexo
da massa são fictícios. Ao final, a suíte remove o contêiner e o volume que criou.
Os testes locais funcionam sem credenciais institucionais. Os perfis `standard` e
`release` avaliam a cobertura com as duas suítes. Execute esses perfis em um clone
Git com o histórico de `develop`. A comparação usa a branch local ou, se ela ainda
não existir no clone, a referência `origin/develop`.

O perfil `standard` executa os testes dos scripts, chama `./mvnw clean verify` e
roda o Gitleaks. O Maven verifica formatação, arquitetura e análise estática e
aplica os limites de cobertura global e das linhas alteradas. O Failsafe também
executa o JAR com heap de 128 MiB e confere a ajuda, a versão, os avisos de licença
e o uso de um driver JDBC externo.

Os dois perfis começam com um build limpo. Os relatórios do Maven ficam em
`target/` de cada módulo. Ao final, o verificador confere os relatórios e os
limites de tamanho dos arquivos e módulos e grava o resultado em
`.quality/runs/<execução>/summary.json`. Se uma etapa anterior falhar, o script
para nesse ponto e o comando informa o erro. Consulte os [limites de qualidade](.quality/policy.json).

No fechamento de uma versão, o perfil `release` usa o OWASP Dependency-Check para
conferir as dependências com a base de vulnerabilidades da NVD. Na STI, o cache
compartilhado fica em `.analysis-cache/dependency-check/` na pasta base dos projetos.
Para reutilizá-lo, substitua `/caminho/base` pelo caminho absoluto da base local.

```bash
MAVEN_ARGS='-DdataDirectory=/caminho/base/.analysis-cache/dependency-check' ./scripts/test/release.sh
```

### Homologação com o JE

O comando abaixo **envia dados ao JE de homologação**. Escolha um banco por execução.
Cada opção usa a mesma massa e as mesmas consultas do teste de integração do respectivo banco.

```bash
./scripts/test/homologation.sh postgresql
# Ou, para validar a origem MariaDB
./scripts/test/homologation.sh mariadb
```

Gere o JAR e configure a instituição e as credenciais de homologação conforme a
[seção de configuração](#autenticação-e-configuração). O comando prepara apenas a
origem local, simula a leitura e confere os lotes, o ambiente `homologation` e o
destino oficial da homologação antes do envio. O JE precisa reconhecer
o código de curso da massa para a instituição utilizada.

O CLI envia os lotes e registra o resultado em
`.state/test-homologation/<banco>/runs/<uuid>/`. O código de saída indica o resultado.
O banco temporário é encerrado ao final. Cada nova chamada com uma das origens
pode reenviar os mesmos registros fictícios. Se houver falha ou resultado incerto,
consulte o relatório antes de iniciar outro envio.

<!-- bundle:start -->
## Operação e Persistência

Use o mesmo `JE_STATE_DIR` em todas as execuções de uma instituição e ambiente.
Com o wrapper, caminhos relativos de estado e consultas partem da pasta do
integrador. A pasta configurada pode permitir escrita a um grupo de confiança
(por exemplo, 770 ou 2770). O operador precisa de acesso efetivo de escrita
e travessia. O CLI preserva as permissões existentes, recusa escrita pública e
mantém a trava contra execuções simultâneas. Os subdiretórios internos têm
permissão 700 e os arquivos criados, 600. Use a mesma conta para operar o
histórico privado. O grupo com escrita na pasta deve ser de confiança, pois
pode renomear entradas nela.
O diretório deve estar em filesystem com permissões POSIX, locks, rename atômico
e fsync. Os snapshots preservam os registros necessários à recuperação; relatórios
em texto, Markdown e JSON apresentam contagens e ocorrências.
O JSON usa `formatVersion: 1`. O resumo `validation` contém as contagens por
campo em `errorsByField`, o total de estudantes distintos com erro no cadastro
em `distinctStudents` e a interseção de sexo e atualização em `sexAndUpdate`.
Registros sem CPF válido são contados separadamente em `unidentifiedStudents`.
O resumo pode estar ausente ou nulo em execuções antigas ou ainda em preparação.

| Código de saída | Significado |
| --- | --- |
| 0 | Operação concluída ou simulação aprovada. Confira se houve pendências locais na homologação. |
| 2 | Uso ou configuração inválida. |
| 3 | Dados rejeitados ou ciclo anterior pendente. |
| 4 | Falha operacional, autenticação, origem ou persistência. |
| 5 | Resultado de envio incerto. Confira com o destino antes de repetir o lote. |

### Ritmo do envio

`run` e `resume` aceitam duas opções por chamada. Voltam aos valores padrão
quando omitidas, inclusive na retomada. Não alteram os SQLs nem o tamanho dos lotes.

| Opção | Padrão | Efeito |
| --- | --- | --- |
| `--parallelism N` | 1 | De 1 a 100 lotes em andamento. Cada resposta libera uma vaga. |
| `--batch-interval 1s` | 1s na homologação oficial do MEC, 0s nos demais destinos | Duração inteira em segundos ou milissegundos, de zero a 24 horas. |

Em série, a espera começa após a resposta. Em paralelo, o intervalo é global
entre os inícios de envio. Com respostas rápidas, o número de lotes simultâneos
pode ficar abaixo do limite. `0s` permite ocupar as vagas sem espera adicional.
O limite vale nas duas fases. Todos os envios de estudantes terminam antes da
seleção das matrículas aptas. Uma simulação não espera nem transmite.

Exemplo **com envio**, para uso autorizado após a simulação.

```sh
./integrador-je run --parallelism 10 --batch-interval 1s --verbose
```

Esses limites são locais. Aumente o paralelismo gradualmente. HTTP 429 suspende
novos envios e o CLI registra os resultados dos lotes já em andamento.

### Pendências e continuidade

Antes do primeiro envio e ao concluir ou pausar, o CLI grava `JE_STATE_DIR/runs/<uuid>/pending.csv`
com permissão 600. `report --run-id <uuid>` recompõe o CSV após uma interrupção.
O arquivo contém erros locais por ocorrência, integrantes de lotes rejeitados
ou sem confirmação e matrículas que aguardam o estudante. Lotes apenas
preparados constam nas contagens do relatório. Sem ocorrências, há só o cabeçalho.

Importe como texto em UTF-8, com vírgula. Confira `escopo` antes de interpretar
`campos`. No escopo `lote`, a indicação se aplica ao conjunto. Vários campos
são separados por `|`. Sem referência interna, `posicao` começa em 1 na
consulta para erros locais ou no lote indicado para envios. A posição pode
mudar em nova leitura. Valores que poderiam iniciar fórmulas recebem um
apóstrofo de proteção. Em históricos antigos, consulte também o relatório
quando faltar a indicação estruturada de campos.

O MEC rejeita **todo o lote** quando informa erro de validação. Em HTTP 400/422
com uma lista de mapas de erros, itens vazios preservam a ordem. Se há um item
por registro, `posicao_erro` identifica o item com erro, contando a partir de 1.
Se a lista for compacta, aparece **posição não informada**, com escopo de lote.
`posicao` continua identificando o integrante do lote. Consulte `motivo` e
`campos` juntos. Uma lista só de itens vazios ou uma resposta desconhecida
não confirma rejeição. Não há repetição automática.

| Arquivo em `JE_STATE_DIR/runs/<uuid>/` | Conteúdo |
| --- | --- |
| `report.md` e `report.json` | Resumo, parâmetros, tentativas, HTTP, horários, duração e erros por campo. No JSON, consulte `batches[].receipts[].errors`. |
| `results.csv` | Índice dos registros preparados, inclusive os que ficaram sem tentativa. Identifica referência, titular e curso quando disponíveis. No incremental, os lotes aceitos já descartados ficam apenas nos totais e descritores. |
| `pending.csv` | Pendências locais e participantes dos lotes rejeitados, bloqueados ou sem confirmação. |
| `errors/<lote>-<tentativa>.json` | Evidência privada do envio com execução, lote, tentativa, HTTP e o texto da resposta em `body`, mesmo para formato desconhecido. |

O arquivo de erro pode conter dados pessoais. O CLI omite segredos identificados
e não arquiva o login, cabeçalhos nem respostas de sucesso. Sem resposta HTTP
não há corpo para guardar. A referência ao arquivo parte da pasta privada da
execução. Restrinja o acesso e defina a retenção. As mensagens do JE são texto
externo. Revise os relatórios antes de compartilhá-los.

Para disponibilizar os quatro relatórios à equipe, prepare opcionalmente
`JE_STATE_DIR/reports` com o grupo autorizado e permissão 750. O grupo precisa
poder atravessar as pastas anteriores. O CLI publica cópias em
`reports/<uuid>/` com permissão 640, sem senha adicional. O histórico de
retomada e os corpos HTTP continuam exclusivos do operador. Sem essa pasta,
todos os arquivos permanecem na área privada. `report --run-id <uuid>` atualiza
as cópias de uma execução antiga, sem consultar a origem ou o JE.

O CLI continua os lotes independentes após rejeição ou HTTP 400/422 inconclusivo.
Neste último caso, mantém o lote sem confirmação e retorna código 5 ao final.
Matrículas só seguem após aceite do estudante nesta execução. Quando necessário,
o CLI divide lotes mistos ainda sem tentativa e registra os novos IDs antes do
envio. Falhas de acesso, transporte ou persistência interrompem a execução.

#### Carga completa na homologação do MEC

Com `JE_ENVIRONMENT=homologation` e a origem oficial em `JE_BASE_URL`,
a simulação e o envio separam os inválidos e as matrículas sem estudante
válido no CSV. Se houver lotes aptos, o CLI segue com eles. O código 0 com
“pendências locais” indica sucesso apenas para a parte válida. Se toda a
seleção for inválida, o código é 3. Falhas na extração ou na gravação do
estado continuam impedindo o envio.

Um novo `run` relê a origem, pode repetir dados e registra os IDs das cargas
completas em aberto da mesma instituição, destino e contrato. Seus históricos
e resultados, inclusive os incertos, permanecem intactos. A regra não se
aplica a `resume`, ao modo incremental nem a outros ambientes ou destinos.

Se uma carga completa de homologação parar com matrículas sem confirmação e
**todos os estudantes já tiverem aceite**, `resume --run-id <uuid>` pode seguir
só com as matrículas pendentes **sem tentativa anterior**. Nessa retomada, o
CLI aplica o intervalo configurado inclusive antes do primeiro lote. O código 5 permanece enquanto
houver resultado incerto. A pausa é uma precaução local. Um HTTP 429
interrompe o envio. Se a resposta trouxer um `Retry-After` válido, o CLI
registra o prazo em UTC e exige a espera antes de retomar.

### Recuperação

Após correções na origem, use nova simulação e novo `run` com a seleção
revisada. Para uma interrupção com os dados preparados ainda válidos, consulte
`resume --help`. Veja `help advanced` para `resolve` e `close`.

Quando houver uma pendência, leia a **Próxima ação** no terminal ou no relatório
Markdown. O CLI indica o motivo e mostra o comando com os IDs da execução e
do lote, quando aplicável. Preencha os valores entre aspas vazias antes de
executar o comando. Decisão, operador, evidência e motivo ficam a cargo da
instituição. Nunca inclua dados pessoais ou credenciais.

No modo incremental, corrija a origem e use `resume --run-id <uuid>` para reler
as pendências da execução mais recente. Novos ciclos também podem selecionar
pendências. Na carga completa, a retomada usa os lotes preparados sem reler
a origem. Fora da homologação do MEC, uma execução pendente bloqueia outro envio. Se o JE rejeitou um
lote da carga completa fora da homologação do MEC, encerre a execução após a conciliação, corrija a origem
e repita a simulação. Confira a seleção antes de autorizar outro envio, pois
uma nova carga pode incluir registros já aceitos.

Quando um lote tiver resultado incerto, confira o destino e registre a decisão
e sua evidência com `resolve` antes de retomar esse lote. Se o MEC confirmar
o recebimento após uma queda de conexão, use `accepted`. Se confirmar que
não o aplicou, `not-applied` permite nova tentativa explícita. Se a carga
ficou desatualizada e não há incertezas, o comando `close` encerra a
execução de forma definitiva após a conciliação. Use `./integrador-je report --run-id <uuid>`
para consultar um resultado e o [guia de conciliação](docs/submission-and-reconciliation.md)
para decidir como tratar cada lote.

Os relatórios não incluem payloads ou credenciais. Os snapshots privados contêm
dados acadêmicos: antes do uso real, defina retenção, proteção, backup e responsável
pela reconciliação.

<!-- bundle:end -->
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
o respectivo `.zip.sha256`. O guia do pacote reúne as seções de operação deste README.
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

<!-- bundle:start -->
## Documentação

- [Visão geral da integração e responsabilidades da instituição](docs/business.md).
- [Dicionário de estudantes e matrículas](docs/data-dictionary.md).
- [Envio, correção e conciliação de lotes](docs/submission-and-reconciliation.md).
<!-- bundle:end -->
- [Histórico de mudanças](CHANGELOG.md).

Para participar do desenvolvimento, consulte o [guia de contribuição](CONTRIBUTING.md)
e o [código de conduta](CODE_OF_CONDUCT.md). Para relatar vulnerabilidades,
use o canal indicado na [política de segurança](SECURITY.md).

<!-- bundle:start -->
## Licença

O Integrador JE CLI é disponibilizado sob a [licença MIT](LICENSE). Os scripts do
Maven Wrapper e as bibliotecas utilizadas possuem licenças próprias, descritas nos
[avisos de terceiros](THIRD_PARTY_NOTICES.md).

<!-- bundle:end -->
## Autoria

- **Raphael Juliano de Medeiros** — concepção, arquitetura e desenvolvimento.
  - Contato: [dev-ufrn@byraphaelmedeiros.com](mailto:dev-ufrn@byraphaelmedeiros.com)
  - Site: [byraphaelmedeiros.com](https://byraphaelmedeiros.com)

<!-- bundle:start -->
## Instituição responsável

**Universidade Federal do Rio Grande do Norte — UFRN**

**Unidade:** Superintendência de Tecnologia da Informação — STI

**Site:** [sti.ufrn.br](https://sti.ufrn.br/)
<!-- bundle:end -->
