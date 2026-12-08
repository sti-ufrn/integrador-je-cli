# Dicionário de estudantes e matrículas

Use este dicionário para relacionar cada informação do sistema acadêmico ao campo
correspondente no JE. A coluna **Formato no CLI** descreve a validação local.
Todas as colunas das duas consultas devem existir. Nas três indicadas como
opcionais, a origem pode retornar SQL `NULL` e o CLI omite a propriedade no JSON.
A coluna técnica opcional `__source_reference` serve para localizar pendências
na instituição e fica fora do contrato transmitido.
O esquema OpenAPI do JE define os campos e os tipos JSON. As tabelas 1 e 5 e as seções 2.1 e 3.1 da
documentação v5 do Bridge/UFSC definem a obrigatoriedade e as regras de negócio.
[Referências e versão do contrato](business.md#alcance-das-referências-públicas).

## Estudantes

Cada registro representa uma pessoa. A instituição deve identificar o cadastro
acadêmico de referência quando a mesma pessoa possui vínculos em mais de um curso.

| Campo | Formato no CLI | Significado e conferência na origem |
| --- | --- | --- |
| `cpfEstudante` | Texto de 11 dígitos | CPF do titular no cadastro acadêmico, com zeros iniciais e sem pontuação. O CLI verifica os dígitos de controle. A instituição confere a titularidade. |
| `nomeCivilEstudante` | Nome completo | Usar o nome civil registrado no cadastro de identificação. Conferir abreviações na origem. |
| `nomeSocialEstudante` | Nome completo, opcional | Usar o nome social informado pelo estudante quando houver registro. Na ausência, deixar nulo. |
| `nomeMae` | Nome completo, opcional | Nome da mãe, conforme a filiação registrada. Usar valor nulo quando a informação estiver ausente. |
| `municipioResidenciaEstudante` | Texto de 7 dígitos, opcional | Código IBGE do município de residência. Conferir o município no endereço do estudante e preservar os sete dígitos. |
| `racaCor` | Inteiro de 0 a 5 | Raça ou cor autodeclarada pelo estudante. Conferir a correspondência com a opção registrada na origem. |
| `sexo` | Inteiro obrigatório, 0 ou 1 | 0 = masculino, 1 = feminino. Corrigir valores ausentes ou desconhecidos na origem, sem presumir um código. |
| `tiposDeficiencia` | Lista de 1 a 13 inteiros de 0 a 12, sem repetição | Preservar todas as categorias aplicáveis. Distinguir “não declarada” e “não se aplica” sem atribuir uma delas a códigos desconhecidos. |
| `dataAtualizacaoCadastro` | Data e hora com segundos e fuso, obrigatória | Última atualização real do cadastro, desde o dia do nascimento até o instante atual. Usar o fuso da origem. O horário da exportação não comprova quando o cadastro mudou. |
| `dataNascimentoEstudante` | Data em `AAAA-MM-DD` | Data de nascimento registrada no cadastro civil do estudante. O CLI aceita datas de até 130 anos atrás e recusa datas futuras. |

Para os três campos de nome, o CLI aceita de 3 a 100 caracteres, pelo menos dois
termos separados por espaço simples, letras (inclusive acentuadas), apóstrofo
reto e hífen. Retorne o nome completo, sem truncar. O limite de 100 segue a
tabela 1 da v5 (p. 4). As seções 2.1.3 a 2.1.5 (pp. 6–7) ainda indicam 60.
Até a confirmação do JE, nomes de 61 a 100 podem gerar rejeição no destino.

Nos nomes opcionais e no município, use nulo quando a informação estiver
ausente. O CLI recusa texto vazio e o código fictício `0000000`. A instituição
verifica a existência do município na tabela do IBGE.
[Códigos dos municípios do IBGE](https://www.ibge.gov.br/explica/codigos-dos-municipios.php).

A comparação com o nascimento usa o dia da atualização em UTC e admite o
mesmo dia. Para detectar atualizações futuras, o CLI compara o instante com
o relógio atual antes de reduzir a precisão. No JSON, converte para UTC com
três casas decimais e sufixo `Z`. Frações menores que um milissegundo são
descartadas no envio. O valor original permanece no lote preparado.

## Matrículas

Cada registro descreve um vínculo acadêmico em um curso. O CLI exige valor
para os oito campos desta tabela.

| Campo | Formato no CLI | Significado e conferência na origem |
| --- | --- | --- |
| `cpfEstudante` | Texto de 11 dígitos, com a mesma validação do cadastro | CPF do titular da matrícula. Incluir esse estudante entre os cadastros selecionados no mesmo ciclo. |
| `identificadorCurso` | Texto de 1 a 8 dígitos | Código e-MEC do curso do vínculo. Confirmar a correspondência com o curso associado à IES no destino. |
| `identificadorMatricula` | Texto de 1 a 24 caracteres | Identificação que a IES atribui à matrícula. Preservar a grafia e os zeros iniciais do registro acadêmico. |
| `turno` | Inteiro de 0 a 4 | Turno correspondente à oferta cursada pelo estudante. Conferir o vínculo quando o curso possui mais de um turno. |
| `situacaoVinculo` | Inteiro de 2 a 7 | Situação do estudante naquele curso na data informada. Conferir o evento acadêmico que fundamenta a classificação. |
| `resultadoBiopsicossocial` | Inteiro de 0 a 2 | Consultar o resultado da avaliação biopsicossocial e verificar se ela se aplica ao vínculo. |
| `dataMatricula` | Data em `AAAA-MM-DD`, a partir de 1900 | Data de ingresso na instituição associada à matrícula. Distinguir o ingresso da renovação semestral do vínculo. |
| `dataSituacaoVinculo` | Data em `AAAA-MM-DD` | Data de referência da situação de vínculo informada. Confirmar com a área acadêmica qual evento e data representam essa situação. |

O identificador da matrícula aceita letras, algarismos, espaço e os símbolos
`" ª ° º * ' ( ) - , . : / &` da seção 3.1.4 da v5. Uma sequência de
espaços sem outro conteúdo é inválida.

Para município e curso, o JSON usa texto com dígitos conforme o OpenAPI e
as figuras 2 e 3 da v5, embora as tabelas os descrevam como inteiros.

O CLI exige que as duas datas da matrícula sejam posteriores ao nascimento do
estudante e admite, no máximo, a data atual em UTC. Também verifica o formato do
código de curso. Cabe à IES conferir se o JE reconhece esse código.
Um identificador interno ou código INEP presente no sistema acadêmico exige
correspondência validada antes do envio. [Cadastro Nacional de Cursos e IES (e-MEC)](https://www.gov.br/mec/pt-br/politica-regulacao-supervisao-educacao-superior/cadastro-nacional-de-cursos-e-ies).

## Códigos de domínio

As correspondências abaixo orientam o mapeamento para o piloto. O CLI verifica
os valores aceitos. A área acadêmica valida o significado atribuído a cada valor
local e confirma com o gestor do JE eventuais mudanças no ambiente de destino.

| Informação | Significado de cada código |
| --- | --- |
| Raça ou cor | 0 = não declarada, 1 = branca, 2 = preta, 3 = amarela, 4 = parda, 5 = indígena |
| Tipos de deficiência | 0 = não declarada, 1 = não se aplica, 2 = baixa visão, 3 = cegueira, 4 = visão monocular, 5 = deficiência auditiva, 6 = deficiência física, 7 = deficiência intelectual, 8 = surdez, 9 = surdocegueira, 10 = deficiência múltipla, 11 = transtorno do espectro autista, 12 = altas habilidades ou superdotação |
| Turno | 0 = não se aplica, 1 = matutino, 2 = vespertino, 3 = noturno, 4 = integral |
| Situação do vínculo | 2 = cursando, 3 = matrícula trancada, 4 = desvinculado do curso, 5 = transferido para outro curso na mesma IES, 6 = formado, 7 = falecido |
| Avaliação biopsicossocial | 0 = não se aplica, 1 = aprovado, 2 = reprovado |

Um resultado de banca em branco precisa de esclarecimento na origem. Atribuir
`0` nesse caso declararia que a avaliação não se aplica. Pela mesma razão, a
instituição deve validar a diferença entre trancamento e desvinculação mesmo
quando o sistema local agrupa ambos como “inativos”.

Na carga preparada, o CLI verifica a unicidade do CPF entre os estudantes e do
par CPF e identificador da matrícula entre os vínculos. Essa verificação local
não estabelece a chave que o JE usa para atualizar uma matrícula existente.
Para tratar duplicidades ou outras pendências, consulte o
[guia de envio e conciliação](submission-and-reconciliation.md).
