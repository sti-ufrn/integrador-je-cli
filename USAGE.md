# Guia de uso do Integrador JE CLI

O integrador da STI/UFRN lê duas consultas do sistema acadêmico, valida os
registros e envia ao Jornada do Estudante (JE) primeiro os cadastros de
estudantes e depois os vínculos de matrícula. Cada execução gera um relatório.

| Quero… | Comando | Efeito |
| --- | --- | --- |
| Identificar a instalação ou consultar a sintaxe | [`--version`, `--about`, `help`](#identificar-a-instalação) | Usa somente o executável. |
| Conferir a configuração e os arquivos SQL | [`validate`](#validar-a-configuração) | Verificação local. Conexão e login são opcionais. |
| Diagnosticar a comunicação desta máquina | [`--test-conn`](#testar-as-conexões) | Testa JDBC, Swagger, login e a estrutura das duas consultas. |
| Conferir os valores antes de autorizar o envio | [`run --dry-run`](#simular-e-enviar-uma-carga) | Lê a origem, valida e grava o resultado localmente. |
| Enviar uma seleção nova ou corrigida | [`run`](#simular-e-enviar-uma-carga) | Relê a origem e transmite os lotes elegíveis. |
| Consultar o resultado ou obter o CSV de pendências | [`report`](#consultar-os-relatórios) | Recompõe os relatórios a partir do histórico local. |
| Continuar uma execução interrompida | [`resume`](#recuperar-uma-execução) | Pode transmitir lotes. Usa os lotes preparados da execução interrompida. |

## Primeiro uso

Escolha o ZIP com JRE 25 da sua plataforma para executar sem instalar Java.
Há pacotes para Linux x64 ou ARM64 com glibc, macOS Intel ou Apple Silicon e
Windows x64. O ZIP universal usa o Java 25 ou superior instalado na máquina.
Extraia o pacote em uma pasta própria com permissão de escrita.

O inicializador procura primeiro o Java em `jre-25/` ao lado do JAR, inclusive
no layout `Contents/Home` do macOS. Depois verifica `JAVA_HOME` e `PATH`.
Em Linux e macOS, abra um terminal nessa pasta e execute:

```bash
./integrador-je --version
test -e .env || (umask 077 && cp .env.example .env)
```

No Windows, abra o PowerShell na pasta extraída:

```powershell
.\integrador-je.cmd --version
if (!(Test-Path .env)) { Copy-Item .env.example .env }
.\integrador-je.cmd run --help
```

Use `.\integrador-je.cmd` nos demais exemplos do guia. Para preservar os bits
de execução no Linux e macOS, extraia o ZIP com `unzip` ou com o utilitário
de arquivos do sistema.

Preencha o `.env`. O modelo seleciona as duas consultas do SIGAA em PostgreSQL
incluídas no pacote. Para MariaDB ou outro esquema acadêmico, indique suas
próprias consultas. Confira a instituição e o destino a cada instalação.
Mantenha o estado de cada combinação de instituição e ambiente em uma pasta própria.

| Variável | O que configurar |
| --- | --- |
| `JE_INSTITUTION` | Identificador local da instituição, como sua sigla. |
| `JE_ENVIRONMENT` | Identifica o ambiente da execução. O padrão é `homologation`. |
| `JE_BASE_URL` | Origem HTTPS fornecida pelo Jornada para a instituição, obrigatória para login, envio e retomada. Informe somente a origem, sem rotas, parâmetros ou credenciais. O CLI não escolhe uma URL pelo nome do ambiente. |
| `SOURCE_JDBC_URL` | Uma origem por execução. Exemplo PostgreSQL: `jdbc:postgresql://localhost:5432/academico`. Em MariaDB: `jdbc:mariadb://localhost:3306/academico`. |
| `SOURCE_USERNAME` e `SOURCE_PASSWORD` | Conta do banco com acesso de leitura às duas consultas. |
| `SOURCE_STUDENTS_QUERY` e `SOURCE_ENROLLMENTS_QUERY` | Os padrões são `queries/sigaa/students.sql` e `queries/sigaa/enrollments.sql`, as consultas do SIGAA incluídas no pacote. Ajuste os caminhos para usar suas próprias consultas. |
| `JE_USERNAME` e `JE_PASSWORD` | Credenciais para autenticar no JE e enviar. A simulação dispensa ambas. |
| `JE_STATE_DIR` | Histórico, lotes e relatórios. O modelo usa `.state/homologation`. Se a propriedade for omitida, o padrão da aplicação é `.state`. |

O wrapper resolve o `.env` e os caminhos relativos a partir da própria pasta.
As variáveis exportadas no ambiente prevalecem. O CLI lê os valores do arquivo
como texto literal. Mantenha o `.env` com permissão 600. [Modelo de configuração](.env.example).

## Identificar a instalação

Ao receber um ZIP ou abrir um chamado, use `--version` para identificar o
executável e `--about` para consultar sua finalidade, o repositório e o
contato institucional. A ajuda funciona antes de configurar o banco ou o JE.

```bash
./integrador-je --version
./integrador-je --about
./integrador-je --help
./integrador-je run --help
./integrador-je resume --help
```

`version` também exibe a versão. Sem argumentos, com `help` ou com `-h`,
o executável mostra a ajuda geral. Cada subcomando aceita `--help` ou `-h`.

## Validar a configuração

Ao instalar ou trocar os SQLs, confira primeiro a configuração e se ambos os
arquivos contêm uma consulta de leitura aceita pelo parser.

```bash
./integrador-je validate
```

Para investigar uma credencial, escolha o teste correspondente. O primeiro
abre uma conexão JDBC. O segundo faz um login real no JE. As duas opções podem
ser combinadas. Nenhuma delas envia registros.

```bash
./integrador-je validate --connect-source
./integrador-je validate --authenticate --verbose
```

## Testar as conexões

Execute o diagnóstico na máquina de operação depois de configurar o acesso.

```bash
./integrador-je --test-conn
```

Leia os cinco resultados em `stderr`.

| Verificação | Como interpretar |
| --- | --- |
| Origem | Abre uma sessão JDBC com a conta configurada. |
| Swagger JE | Faz `GET /api/recebimento/swagger-ui/index.html`. HTTP 200 confirma a resposta da página. Redirecionamentos, 404 ou 405 geram aviso. |
| Autenticação JE | Faz `POST /api/recebimento/auth/login` com `usuario` e `senha`. Exige HTTP 200 e um `accessToken` válido para o cliente. O token é descartado. |
| Consulta de estudantes | Com JDBC disponível, prepara o SQL e confere os parâmetros, os aliases e os tipos JDBC. |
| Consulta de matrículas | Faz a mesma conferência para o segundo SQL, independentemente do resultado do primeiro. |

A consulta ao Swagger ocorre somente em `--test-conn`. O diagnóstico tenta o login
mesmo quando o Swagger está bloqueado ou o banco falha. Sem `JE_BASE_URL` ou
sem credenciais do JE, o login aparece como `NÃO TESTADA` e há erro de configuração. Sem acesso ao banco, as
duas consultas ficam sem teste. Os indicadores são `OK`, `AVISO`, `FALHA` e
`NÃO TESTADA`. Com o wrapper em um terminal, o diagnóstico usa cores.
Para obter texto simples, use `NO_COLOR=1 ./integrador-je --test-conn`.
O limite é de 10 segundos para JDBC e Swagger em paralelo, até
30 para o login e mais 10 para os SQLs em paralelo. Nenhum registro acadêmico
é extraído. A v5 prevê inativação após cinco tentativas incorretas de login.
Em caso de recusa, confirme o acesso com o gestor antes de repetir.

## Simular e enviar uma carga

**Antes do envio**, simule as consultas. O CLI lê os registros em uma transação
somente de leitura, valida os valores e vínculos e grava o relatório e as
pendências. Confira os totais de estudantes e matrículas, inclusive quando a
simulação terminar com código 0. O dry-run funciona sem URL e sem credenciais
do JE. Para simular com as mesmas regras da carga completa de homologação,
configure `JE_ENVIRONMENT=homologation` e a origem oficial em `JE_BASE_URL`.

```bash
./integrador-je run --dry-run --verbose
```

**Com o envio autorizado**, execute uma nova carga. `run` volta a consultar o
banco, portanto uma correção feita depois da simulação já pode aparecer. O
login usa um token mantido em memória. Os lotes levam até 100 registros.

```bash
./integrador-je run --verbose
```

Todos os lotes de estudantes terminam antes da seleção das matrículas aptas.
Só seguem os vínculos de titulares com aceite nesta execução. Na carga completa
da homologação oficial do MEC, o CLI separa os registros localmente inválidos e
os vínculos sem estudante válido em `pending.csv`. Se houver registros aptos,
eles podem seguir. Se todos forem inválidos, a simulação indica código 3.
Nos demais destinos, erros locais na carga completa impedem o envio da seleção.

**Para ajustar o ritmo**, informe as opções em cada `run` ou `resume`. Este
exemplo de envio permite até dez lotes simultâneos, com um início por segundo.

```bash
./integrador-je run --parallelism 10 --batch-interval 1s --verbose
```

`--parallelism` aceita de 1 a 100 e começa em 1. `--batch-interval` aceita
durações inteiras em `s` ou `ms`, de `0s` a `86400s`, inclusive `250ms`. O
padrão é `1s` com `homologation` e o host oficial do MEC, e `0s` nos demais
destinos. Em série, o intervalo conta após a resposta. Em paralelo, vale
entre os inícios de envio de todos os lotes. A simulação dispensa essa espera.

**Para tentar a leitura da origem diretamente**, use `--skip-conn-check`.
A opção pula o pré-teste JDBC de `run`, inclusive na simulação.

```bash
./integrador-je run --dry-run --skip-conn-check
```

O envio e a retomada acessam diretamente a API configurada e podem prosseguir
mesmo quando o Swagger está indisponível. A opção preserva a exigência de URL
para o envio, a autenticação e a validação dos dados. É incompatível com
`--test-conn`. Na retomada incremental, o CLI também confere a identidade da
origem e as consultas configuradas, sem abrir uma sessão JDBC.

## Consultar os relatórios

Copie o identificador da execução mostrado no resultado. Nos exemplos de
consulta e recuperação, substitua os identificadores fictícios pelos do seu relatório.

```bash
RUN_ID='00000000-0000-4000-8000-000000000001'
./integrador-je report --run-id "$RUN_ID"
./integrador-je report --run-id "$RUN_ID" --format markdown
./integrador-je report --run-id "$RUN_ID" --format json
```

`report` consulta o histórico e recompõe as saídas locais. Pode ser usado após
uma interrupção. `run`, `resume` e `report` aceitam `--format text` (padrão),
`markdown` ou `json`. O relatório sai em `stdout`. `--verbose` em `validate`,
`run` ou `resume` envia o progresso a `stderr`, que pode ser acompanhado sem
misturá-lo ao JSON.

| Arquivo em `JE_STATE_DIR/runs/<uuid>/` | Quando usar |
| --- | --- |
| `report.md` e `report.json` | Conferir totais, próxima ação, tentativas, horários, HTTP e erros. No JSON (`formatVersion: 1`), consulte `outcome`, `exitCode`, `counts` e `batches[].receipts[].errors`. |
| `pending.csv` | Localizar ocorrências na origem e participantes de lotes rejeitados, bloqueados ou incertos. Sem ocorrências, contém só o cabeçalho. |
| `results.csv` | Ver também os registros preparados que ainda aguardam tentativa. No incremental, lotes aceitos cujos dados já foram descartados permanecem apenas nos totais e descritores. |
| `errors/<lote>-<tentativa>.json` | Conferir o status HTTP e o corpo da resposta de envio em `body`, inclusive em formato desconhecido. O CLI omite segredos reconhecidos. A evidência pode conter dados pessoais. |

O resumo `validation` no JSON, quando disponível, traz `errorsByField`,
`distinctStudents` e `sexAndUpdate`. Estudantes com CPF inválido ficam em
`unidentifiedStudents`. Importe os CSVs como texto UTF-8 separado por vírgula.
Em `pending.csv`, `posicao` localiza o registro e `posicao_erro` indica a
posição do erro somente quando ela é conhecida. Um erro de validação rejeita
o lote inteiro. Uma indicação com escopo `lote` e “posição não informada”
requer conferir todos os participantes. [Exemplo de rejeição e correção](docs/submission-and-reconciliation.md#rejeição-de-validação).

| Código de saída | Interpretação |
| --- | --- |
| 0 | Comando concluído. Em homologação, uma carga completa pode ter sucesso com pendências locais. |
| 2 | Uso ou configuração inválida. Confira os argumentos, credenciais exigidas e caminhos das consultas. |
| 3 | Rejeição ou pendência que impede a operação solicitada. Consulte o relatório. |
| 4 | Falha operacional, de acesso, comunicação ou persistência. Confira a mensagem da etapa. |
| 5 | Lote com resultado incerto. Consulte a tentativa antes de decidir sobre reenvio. |

`run` e `resume` devolvem o resultado da execução. Um `report` bem-sucedido
retorna 0 inclusive quando o histórico lido registra 3 ou 5. Em automação,
consulte o campo `exitCode` do JSON para obter o resultado da carga anterior.

## Recuperar uma execução

| O que aconteceu | Como prosseguir |
| --- | --- |
| A equipe corrigiu dados ou a consulta de uma carga completa | Inclua todos os registros a reconsiderar e os titulares das matrículas. Faça novo `run --dry-run`, confira o CSV e, com autorização, novo `run`. A retomada da carga antiga usaria os dados preparados antes da correção. |
| A execução parou e os dados preparados ainda estão válidos | Veja `report` e a **Próxima ação**. Se for retomável, use `resume` com o UUID do envio. |
| O JE respondeu HTTP 429 | O CLI suspende novos envios e registra os que já começaram. Consulte o histórico. Respeite `Retry-After` quando informado. O lote que recebeu 429 fica incerto. |
| Um HTTP 400/422 traz validação reconhecida | O lote inteiro foi rejeitado e os lotes independentes podem continuar. Use o CSV para preparar a próxima seleção. |
| Um HTTP 400/422 tem corpo inconclusivo | O lote fica incerto e os lotes independentes podem seguir. O CLI preserva a evidência e não repete o lote automaticamente. |

Por exemplo, após restabelecer o acesso e conferir a próxima ação, este comando
**pode enviar registros**. Ele retoma a execução com um lote por vez.

```bash
./integrador-je resume --run-id "$RUN_ID" --parallelism 1 --batch-interval 1s --verbose
```

Tanto na carga completa quanto na incremental, `resume` continua com os dados
preparados naquela execução. Se uma chamada terminou sem confirmação, o CLI
preserva o lote e pode continuar pelos lotes nunca tentados. Matrículas
dependem do aceite do titular na mesma execução. O prazo de `Retry-After`
vale também para uma nova tentativa de envio no mesmo contexto.

**Após corrigir a origem**, use `run --dry-run` e faça um novo `run` com a
seleção revisada. Na carga completa, cada execução relê as consultas e pode
repetir registros já aceitos. Uma execução anterior em aberto da mesma
instituição, ambiente, destino e contrato mantém seu histórico.

No incremental, cada novo ciclo relê a janela de alterações e as pendências.
Registros selecionados que já têm envio sem confirmação ficam retidos, mesmo
se voltarem pela data de atualização. O relatório indica “registros retidos” e os conta como pendentes, mesmo quando
o ciclo termina com código 0. O CSV indica `sem_confirmacao_anterior`
e o lote original. Uma matrícula de titular nessa situação também aguarda.
Para um reenvio deliberado, prepare uma carga completa filtrada e inclua os
titulares das matrículas. Apenas o ciclo incremental mais recente admite retomada.

Acompanhe a conferência externa no sistema de chamados da instituição. Anexe o
relatório ou CSV revisado e informe os IDs de execução e lote. O histórico
local preserva a resposta observada, inclusive depois de uma nova carga.
[Regras de envio e conciliação](docs/submission-and-reconciliation.md).

## Consultas e drivers JDBC

### Consultas do SIGAA

O pacote inclui as consultas de carga completa usadas pela UFRN em PostgreSQL.
Elas selecionam discentes de graduação regular e aplicam filtros de situação
acadêmica. Antes de simular, confira o recorte e os mapeamentos com a equipe
responsável pelo SIGAA da sua instituição.

- **Estudantes.** A consulta seleciona um cadastro por CPF e usa
  `id_pessoa` como referência local. Confira as colunas de nome civil e social,
  a função `sem_acento`, os códigos de raça/cor e deficiência e o fuso
  `America/Fortaleza` da atualização cadastral. O município `1000000` é
  retornado como nulo. [SQL de estudantes](queries/sigaa/students.sql).
- **Matrículas.** A consulta usa `id_discente` como referência local e obtém o
  identificador do curso de `curso.codigo_inep`. Confira esse código com o
  cadastro de cursos do Jornada, além das correspondências de turno e situação
  do vínculo. [SQL de matrículas](queries/sigaa/enrollments.sql).

Para personalizar, copie os SQLs para `queries/local/`, aponte as duas variáveis do
`.env` para as cópias e execute `run --dry-run` para conferir a seleção.
Em um clone Git, guarde consultas privadas fora do repositório e use caminhos
absolutos no `.env`. A pasta `queries/` faz parte do código distribuído.

### Contrato das consultas

Forneça um único `SELECT` ou `WITH` de leitura por arquivo. Use os aliases
exatos do contrato, inclusive para os campos opcionais. No PostgreSQL,
preserve as maiúsculas com aspas duplas e, no MariaDB, com crases. O
parser pode recusar construções específicas do dialeto. A lista
`tiposDeficiencia` pode vir como array SQL do PostgreSQL ou como texto JSON
do MariaDB. As consultas devem incluir os titulares das matrículas na mesma
seleção e usar tabelas com suporte a snapshot. [Dicionário de dados](docs/data-dictionary.md).

Opcionalmente, retorne `__source_reference` com um identificador interno
estável, único por consulta, não vazio, de até 256 caracteres e sem caracteres
de controle. Ele identifica o registro no histórico e no CSV e fica fora do
JSON enviado. Evite nomes ou CPF. Esse alias sozinho mantém a carga completa.

O CLI identifica o modo incremental quando pelo menos uma consulta contém
parâmetros nomeados. Nesse modo, forneça as referências em ambos os conjuntos.
Os parâmetros suportados são `:students_since`, `:enrollments_since`,
`:current_cutoff`, `:pending_student_ids` e `:pending_enrollment_ids`. Na
primeira carga os cortes anteriores são nulos. Em `IN`, uma lista vazia é
representada por `NULL`. Compare IDs como texto e inclua as pendências mesmo
fora do corte, além dos titulares das matrículas selecionadas. Verifique na
origem como a seleção trata transações confirmadas depois da leitura.

### Usar um driver JDBC externo

PostgreSQL e MariaDB já funcionam com os drivers incluídos no ZIP. Para usar
uma versão específica do driver, obtenha o JAR do fornecedor, confira seu
checksum e salve-o em uma pasta legível pela conta que executa o CLI. No
`.env` da instalação, configure a URL e a classe para **uma** das origens:

| Banco | Exemplo de `SOURCE_JDBC_URL` | `SOURCE_DRIVER_CLASS_NAME` |
| --- | --- | --- |
| PostgreSQL | `jdbc:postgresql://localhost:5432/academico` | `org.postgresql.Driver` |
| MariaDB | `jdbc:mariadb://localhost:3306/academico` | `org.mariadb.jdbc.Driver` |

Defina `LOADER_PATH` na sessão que iniciará o wrapper, ou no ambiente do
serviço agendado. O inicializador Java lê esse caminho antes de o CLI abrir
o `.env`. Estes exemplos usam um JAR do PostgreSQL salvo com o nome
`postgresql.jar`. Para MariaDB, substitua o caminho pelo do respectivo JAR.

**Linux ou macOS**

```bash
export LOADER_PATH="/opt/drivers/postgresql.jar"
./integrador-je validate --connect-source
```

**Windows (PowerShell)**

```powershell
$env:LOADER_PATH = (Resolve-Path 'C:\drivers\postgresql.jar').Path
.\integrador-je.cmd validate --connect-source
```

`validate --connect-source` verifica o acesso ao banco. Depois, use
`run --dry-run` para verificar a leitura e os tipos retornados pelas duas
consultas. Para voltar ao driver incluído, remova `LOADER_PATH` do ambiente
e a configuração opcional `SOURCE_DRIVER_CLASS_NAME` do `.env`.

O CLI implementa os dialetos PostgreSQL e MariaDB. Usar outra família de
bancos, como SQL Server ou Oracle, exige implementar o respectivo dialeto
no integrador. A troca do JAR só substitui o driver de uma origem suportada.

### Outros parâmetros de execução

O CLI também aceita `JE_BATCH_SIZE`
(1 a 100, padrão 100), `SOURCE_FETCH_SIZE` (padrão 500),
`SOURCE_TIMEOUT_SECONDS` (60), `JE_HTTP_TIMEOUT` (30s) e `JE_TOKEN_VALIDITY`
(até 3h, limitada pela expiração informada pelo JWT). [Avisos de terceiros](THIRD_PARTY_NOTICES.md).

## Operação e Persistência

Em Linux e macOS, use um sistema de arquivos POSIX com travas e substituição atômica. A pasta
de estado pode ser gravável por um grupo de confiança (770 ou 2770). O CLI
recusa escrita pública e protege as execuções com uma trava. Subdiretórios
privados e arquivos de estado usam permissões 700 e 600. Opere o mesmo
histórico com a mesma conta e mantenha backup. Os lotes e respostas HTTP
podem conter dados pessoais. Defina acesso e retenção antes da primeira carga.

No Windows, use um volume NTFS local e execute com a mesma conta. O CLI cria
a pasta do histórico com ACL privada, força a gravação do arquivo e substitui
o manifesto atomicamente. Diretórios de histórico preexistentes precisam ter
acesso restrito a essa conta.

Em sistemas POSIX, para compartilhar os quatro relatórios derivados com uma equipe, prepare
`JE_STATE_DIR/reports` com o grupo autorizado e permissão 750. O grupo precisa
conseguir atravessar os diretórios anteriores. As cópias em `reports/<uuid>/`
têm permissão 640. As evidências em `errors/` ficam com o operador.

Para atualizar a instalação, pause o agendamento, aguarde o fim da carga e
faça backup do `.env`, das consultas e do estado. Verifique o checksum da
nova versão, extraia em uma pasta vazia e copie para a instalação o wrapper,
o JAR, o modelo `.env.example`, os guias e as licenças. Compare os dois SQLs
distribuídos em `queries/sigaa/` com os da instalação antes de substituí-los.
Se a instalação usava consultas próprias nos antigos caminhos padrão,
informe os caminhos dessas cópias no `.env` antes de executar a nova versão.
Confira `--version` e `validate` antes de voltar a operar.
`report` permite consultar históricos
anteriores. A retomada exige o mesmo contrato. Antes de trocar de contrato,
confira os relatórios anteriores e a seleção da próxima carga.

**Projeto e contato** · [Repositório do Integrador JE CLI](https://github.com/sti-ufrn/integrador-je-cli) · [STI/UFRN](https://sti.ufrn.br/) · [Licença MIT](LICENSE).
