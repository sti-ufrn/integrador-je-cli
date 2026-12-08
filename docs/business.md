# Integração com a Jornada do Estudante

O `integrador-je-cli` permite que uma instituição de ensino superior (IES)
envie à Jornada do Estudante (JE) dois conjuntos de informações do seu sistema
acadêmico. O cadastro de **estudantes** identifica a pessoa. A **matrícula**
descreve seu vínculo com um curso, a situação desse vínculo e as
datas correspondentes. Uma pessoa pode ter mais de uma matrícula.

A área acadêmica define quem entra no envio e o significado dos registros. A
equipe técnica traduz essas decisões em duas consultas, uma por conjunto de
dados. O SIGAA da UFRN é uma referência de origem. Outras instituições podem
usar seus próprios sistemas e mapeamentos.

## Fluxo de negócio

```mermaid
flowchart LR
    A[Banco acadêmico] --> B[Selecionar estudantes e matrículas]
    B --> C[Validar e organizar em lotes]
    C --> D[Enviar estudantes]
    D --> E[Enviar matrículas]
    E --> F[Registrar resultados e pendências]
```

As consultas devem incluir o estudante de cada matrícula selecionada. O CLI envia
os lotes de estudantes antes dos de matrículas porque o JE precisa reconhecer o
estudante para receber o vínculo. O CLI exige o aceite do titular na própria
execução antes de transmitir sua matrícula. Cada lote comporta até 100 registros
do mesmo tipo. O relatório registra o resultado do serviço de recebimento.
A visualização de informações no aplicativo do estudante é uma etapa distinta.

Para elaborar as consultas, use o [dicionário de estudantes e matrículas](data-dictionary.md).
Para acompanhar uma carga ou decidir sobre um reenvio, consulte o
[guia de envio e conciliação](submission-and-reconciliation.md).

## Decisões antes do primeiro envio

| Decisão | O que a instituição precisa definir |
| --- | --- |
| População e período | Cursos, campi, situações de vínculo e períodos que entram na primeira carga. Definir também como tratar vínculos encerrados e correções retroativas. |
| Correspondência dos dados | Identificar a fonte de cada campo e quem pode confirmar sua interpretação. Conferir o curso no destino e revisar as equivalências das situações acadêmicas com a equipe responsável pelo Censo da Educação Superior. |
| Atualizações | Definir a frequência de envio e quais alterações de estudante ou matrícula precisam gerar uma atualização. Verificar se as datas da origem permitem recuperar mudanças feitas após a carga inicial. |
| Autorização e conferência | Designar quem autoriza o envio de dados reais, quem corrige os registros acadêmicos e quem confere com o destino os lotes de resultado incerto. A homologação com dados fictícios testa o fluxo técnico. O envio real depende da autorização institucional aplicável. |

O Censo oferece uma referência para discutir casos como trancamento, transferência
e conclusão de curso. A IES deve verificar se a regra usada em sua declaração
anual representa a situação do vínculo na data de referência do envio à JE.
[Censo da Educação Superior do Inep](https://www.gov.br/inep/pt-br/areas-de-atuacao/pesquisas-estatisticas-e-indicadores/censo-da-educacao-superior).

## Responsabilidade e proteção dos dados

A STI/UFRN mantém o CLI. Cada instituição responde pela seleção, qualidade e
autorização de compartilhamento dos seus dados e define seu canal de contato com
o gestor do JE para validar cadastros e esclarecer resultados. O contato para
assuntos de manutenção da ferramenta está no [site da STI/UFRN](https://sti.ufrn.br/).

Os registros incluem CPF, sexo, raça ou cor, deficiência e resultado da avaliação biopsicossocial. Além
da base acadêmica, as cópias locais preparadas para retomada contêm dados
pessoais. Os relatórios podem trazer referências que permitem localizar uma
pessoa na origem. A instituição deve definir quem pode acessar esses materiais,
por quanto tempo conservá-los e como proteger, recuperar e descartar as cópias
sem comprometer conciliações em aberto. Para comunicar uma ocorrência, use o
identificador da execução e do lote em canal autorizado. A referência legal é a
[Lei Geral de Proteção de Dados Pessoais](https://www.planalto.gov.br/ccivil_03/_ato2015-2018/2018/lei/l13709.htm).

## Alcance das referências públicas

O Conjunto Mínimo de Dados da Educação apresenta o contexto da Jornada do
Estudante. O manual de recebimento publicado pelo MEC em 2025 descreve uma
integração mais ampla. Ambos ajudam a entender a iniciativa. O escopo deste
CLI se limita ao cadastro de estudantes e às matrículas. Entre os materiais do
piloto, as edições v2 e v3 são referências históricas. O contrato adotado para
estudantes e matrículas está identificado abaixo.
[Conjunto Mínimo de Dados da Educação](https://www.gov.br/mec/pt-br/jornadadoestudante/arquivos/CMDE_03.02.2023.pdf#page=6) ·
[Manual de recebimento do MEC](https://www.gov.br/mec/pt-br/jornadadoestudante/arquivos/API_JE_24Jul2025.pdf).

O dicionário segue a API `v1` consultada na homologação do MEC em **04/12/2026**
e a revisão **v5**, de **30/11/2026**, do documento *Integrador de Dados da
Educação Superior* do Bridge/UFSC.
O esquema descreve duas operações de recebimento, com dez campos de estudantes
e oito de matrículas, e exige autenticação Bearer JWT. O acesso à documentação
pode depender da liberação do IP da instituição.

O OpenAPI define as rotas e os tipos JSON. A v5 complementa o esquema com a
obrigatoriedade dos campos, os códigos e as regras de validação dos lotes.
O dicionário indica como o CLI trata as diferenças entre essas fontes.

O gestor do MEC cadastra até dez IPs autorizados por instituição. O login em
`POST /api/recebimento/auth/login` exige credenciais válidas e IP autorizado.
O token tem validade de três horas. A v5 prevê inativação da credencial após
cinco tentativas incorretas. Em caso de recusa, verifique o motivo com o gestor
antes de repetir o login.

[Swagger de homologação](https://hmg-jornadadoestudante.mec.gov.br/api/recebimento/swagger-ui/index.html) ·
[Esquema OpenAPI de homologação](https://hmg-jornadadoestudante.mec.gov.br/api/recebimento/je-docs).
