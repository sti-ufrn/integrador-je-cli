# Envio, correção e conciliação de lotes

Um **ciclo** reúne os estudantes e matrículas selecionados para uma execução.
Um **lote** contém de 1 a 100 registros de um só tipo e recebe um resultado
próprio. Para decidir sobre uma correção ou um reenvio, consulte o lote no
relatório da execução. Um mesmo ciclo pode ter lotes aceitos e rejeitados.

## Seleção e envio

1. **Primeira carga.** A IES define a população e o período autorizado. Seleciona os vínculos e inclui o cadastro de cada estudante correspondente, inclusive quando várias matrículas pertencem à mesma pessoa.
2. **Preparação.** O CLI lê os dois conjuntos em uma mesma visão da origem, confere os dados e organiza os lotes antes do primeiro envio. Uma simulação permite examinar contagens e ocorrências sem transmitir. Convém conferir no relatório tanto o total selecionado quanto as rejeições locais.
3. **Recebimento.** O CLI envia primeiro os lotes de estudantes e depois os de matrículas. Lotes independentes seguem após rejeição confirmada ou HTTP 400/422 inconclusivo. Neste último caso, o lote fica sem confirmação e pode ser acompanhado em chamado institucional. Falhas de transporte ou acesso interrompem a execução. Só seguem as matrículas de estudantes com aceite confirmado na execução, inclusive quando é preciso separar lotes mistos ainda sem tentativa.
4. **Ciclos incrementais.** As consultas da IES selecionam as alterações desde o corte anterior, segundo o relógio da origem, e incluem as referências pendentes, mesmo que estejam fora do período. A seleção de estudantes deve abranger também os titulares das matrículas que voltam para correção.

Para adotar a carga incremental, a IES precisa identificar cada registro por
uma referência interna estável e conferir quais alterações atualizam as datas
usadas nas consultas. Uma correção acadêmica retroativa pode ocorrer **hoje**
e se referir a uma matrícula de um semestre anterior. Selecionar somente pela
data de ingresso perderia essa correção. Também é preciso avaliar as alterações
iniciadas antes de um corte que só ficam visíveis no banco depois da leitura.

## Carga completa na homologação do MEC

Quando o ambiente é `homologation` e a origem HTTPS configurada corresponde
à homologação oficial do MEC, os registros inválidos e os
vínculos sem estudante válido ficam no CSV. O CLI permite transmitir os
demais. Confira as contagens mesmo quando a simulação passar. Uma nova
seleção pode incluir registros já enviados e corrigidos. O relatório indica
as execuções anteriores em aberto do mesmo contexto. Elas mantêm
seus resultados e dispensam conciliação para iniciar uma nova carga. Um
prazo de espera do serviço registrado no histórico também vale para o novo envio.

Após uma interrupção, uma **retomada** envia os lotes preparados elegíveis.
Matrículas de estudantes com aceite confirmado podem seguir, mesmo quando há
outros estudantes sem confirmação. O padrão na homologação é um lote por vez com intervalo
de um segundo. O operador pode ajustar o paralelismo e o intervalo global.
Mesmo com lotes simultâneos, a etapa de estudantes termina antes da de matrículas.
O HTTP 429 suspende novos envios. O CLI aguarda os que já começaram e registra
cada resposta. Respeite o prazo informado pelo JE, quando
disponível. Esta pausa local não garante uma cota de chamadas no serviço.

A conferência de resultados incertos fica no chamado da instituição. O relatório
original continua distinguindo as tentativas sem confirmação dos aceites.

## Como decidir a partir do resultado

Na simulação, o resumo de erros locais conta estudantes distintos com pendências
no cadastro pelo CPF válido, sem exibir esse identificador. Um estudante com
dois campos inválidos conta uma vez no total e aparece nas duas contagens por
campo. Há uma contagem específica para quem tem erros tanto em `sexo` quanto
em `dataAtualizacaoCadastro`. Registros sem CPF válido ficam em contagem separada.
Os erros de matrículas são discriminados por campo, separadamente dos de cadastro.
Se a extração falhar, as contagens abrangem apenas os registros já lidos.

O arquivo privado `pending.csv` identifica as ocorrências e as matrículas que
aguardam o estudante. O escopo `lote` indica os participantes de um lote com
problema. Não atribua o erro a todos eles. A referência interna é opcional na
carga completa e permite localizar o registro sem divulgar seu cadastro.
Informar a referência, por si só, mantém a carga completa.

### Rejeição de validação

Segundo a orientação do MEC, um erro de validação impede o aceite de todo
o lote. Por exemplo, se três matrículas recebem a resposta
`[{}, {"identificadorCurso":"Curso não cadastrado"}, {}]` com HTTP 400,
o problema apontado está na segunda matrícula. As três ficam pendentes.
Se houver apenas o mapa de erro na lista para as três matrículas, o relatório
indica **posição não informada**. Identificar um campo não basta para atribuir
o problema a uma pessoa. Uma resposta sem erro explícito reconhecível em
HTTP 400/422 continua sem confirmação.

O status HTTP isolado também pode ser insuficiente para comprovar aceite.
Por exemplo, HTTP 200 acompanhado de uma página HTML fica sem confirmação.
HTTP 401/403 no *envio* deixa o lote pendente e exige verificar a autorização
da credencial. HTTP 429 deixa o lote tentado incerto e pausa novos envios.

Após a correção pela equipe responsável, a instituição pode selecionar todos
os integrantes do lote rejeitado em uma nova carga. Inclua cada titular uma
vez para dar suporte às matrículas. Compare os IDs esperados com os retornados
e mantenha na lista os que não aparecerem. A confirmação de recebimento pela
API não comprova o processamento posterior.

Use o relatório e o CSV para localizar a pendência. Se for necessário conferir
a resposta original, o operador pode consultar a evidência privada da tentativa.
Esse arquivo pode conter dados pessoais e fica separado dos relatórios da equipe.

Se a instituição decidir adiar um cadastro, deve também adiar suas matrículas
e programar a inclusão de ambos após a correção na origem.

| Situação no relatório | O que se sabe | Quem age e como prosseguir |
| --- | --- | --- |
| Erro de validação na origem | O CLI identificou um dado inválido antes do envio daquele registro. | A área acadêmica corrige o cadastro ou a equipe técnica corrige o mapeamento, conforme a causa. Na carga completa fora da homologação do MEC, um registro inválido impede o envio de toda a seleção. Na incremental, os registros válidos podem seguir e os inválidos ficam pendentes para nova leitura. |
| Lote aceito | O serviço de recebimento confirmou a aceitação daquele lote. | A equipe que acompanha a execução registra o resultado e verifica os demais lotes. Um estudante já aceito pode voltar como apoio a uma matrícula pendente em um ciclo incremental. |
| Lote rejeitado pelo JE | Uma rejeição de validação reconhecida abrange o lote inteiro. A mensagem pode apontar um campo sem identificar qual registro causou o problema. | A equipe responsável confere os registros e cadastros envolvidos e corrige a causa. A nova carga deve incluir todos os integrantes do lote e os titulares das matrículas. |
| Resultado incerto | O envio foi iniciado e falta confirmação conclusiva. Isso pode ocorrer se a conexão cair depois da transmissão ou se o processo parar enquanto aguardava a resposta. | A instituição anexa o relatório revisado ao chamado, identifica a execução e o lote e confere o resultado com o JE. Um reenvio autorizado pode ser feito em uma nova carga completa filtrada. |

Após uma interrupção técnica, consulte o estado dos lotes, regularize o acesso e
retome os envios elegíveis. Quando houver correção na origem, valide uma nova
seleção. [Comandos de operação e persistência](../README.md#operação-e-persistência).

## Exemplo de correção de uma matrícula

Um lote de 30 matrículas foi rejeitado porque o JE não reconheceu um curso.
A equipe acadêmica confere os cursos das 30 matrículas e identifica uma
correspondência incorreta. A equipe responsável corrige o mapeamento e confirma
o cadastro do curso no destino. As 30 matrículas do lote precisam
ser reconsideradas, inclusive as que já continham o código correto.

No novo ciclo incremental, o CLI relê na origem os registros pendentes e os
estudantes necessários. Se uma referência pendente deixar de aparecer na consulta,
ela continua pendente para conferência. Na carga completa, a instituição deve
considerar também quais lotes já foram aceitos ao definir a nova seleção. O
JE informa na v5 que os dados mais recentes substituem os anteriores. Essa
regra não garante que repetir um envio produza o mesmo efeito.

Se o relatório desse exemplo mostrasse **resultado incerto**, o primeiro passo
seria conferir se o destino aplicou o lote. Corrigir o mapeamento ou repetir a
transmissão antes dessa resposta deixaria a instituição sem saber qual versão
foi recebida. Conserve as decisões no chamado com o ID da execução e use referências
internas sem CPF ou nome para localizar os registros.

As regras de estado e retomada descritas aqui são comportamentos do
`integrador-je-cli`. As responsabilidades sobre as consultas e sobre o acesso
aos registros estão na [visão geral da integração](business.md).
