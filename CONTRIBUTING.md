# Como contribuir

Contribuições para o Integrador JE CLI são bem-vindas. Antes de iniciar uma
alteração de maior alcance, descreva o problema e a solução proposta em uma
issue para facilitar a discussão com os mantenedores.

A STI/UFRN é responsável pela manutenção do projeto. Para contato institucional,
consulte o [site da STI/UFRN](https://sti.ufrn.br/).

## Desenvolvimento

1. Prepare os requisitos descritos no [README](README.md#desenvolvimento-local).
2. Crie uma branch `feature/<nome>` a partir de `develop` para a alteração.
3. Faça uma mudança focada e inclua testes quando forem necessários para verificar
   o comportamento.
4. Execute `./scripts/test/standard.sh` e registre o resultado, incluindo eventuais
   verificações que não puderam ser executadas. Para trabalhar em um único banco,
   consulte os [comandos de teste](README.md#build-testes-e-qualidade).
5. Se a mudança afetar um comando, revise a ajuda do executável, o exemplo
   correspondente no [guia de uso](USAGE.md) e o [registro de mudanças](CHANGELOG.md).
   O guia também é o README do ZIP. Use links que funcionem na pasta extraída.
   Para alterações de contrato, atualize o [dicionário de dados](docs/data-dictionary.md)
   e os testes com o JE simulado.
6. Ao enviar uma proposta de alteração, direcione-a a `develop` e explique o
   problema, a solução e como ela foi validada.

### Verificações do pull request

Abra o PR para `develop`, inclusive a partir de um fork. A CI roda novamente
a cada atualização. **Build e QA** compila, executa os testes de unidade e de
integração em PostgreSQL e MariaDB com JE simulado, mede a cobertura da
alteração e verifica a qualidade e a presença de segredos. **Distribuição
Windows** extrai e executa os pacotes com e sem Java e confere os relatórios.
Os jobs de PR têm acesso de leitura. Contribuidores podem acompanhar falhas
na aba *Checks* e enviar a correção na mesma branch. O GitHub pode pedir a
um mantenedor que libere a primeira execução de um colaborador externo.

Os dois checks são obrigatórios nas regras de `develop` e `main`.
O ensaio completo da release acrescenta PIT,
SBOM, licenças, NVD e testes nativos dos cinco pacotes.

### Versionamento e histórico de mudanças

A partir da `1.0.0`, a interface pública do CLI inclui os comandos e opções,
os códigos de saída, as configurações, o contrato de retorno dos SQLs e os
campos documentados dos relatórios JSON e CSV. Ao escolher a próxima versão,
considere o efeito sobre quem opera o CLI ou automatiza seu uso.
[Guia de uso](USAGE.md) · [Dicionário de dados](docs/data-dictionary.md) · [SemVer 2.0.0](https://semver.org/lang/pt-BR/).

| Incremento | Quando usar | Exemplo a partir de `1.0.0` |
| --- | --- | --- |
| `MAJOR` | Uma mudança incompatível exige adaptação, como remover uma opção pública ou tornar obrigatório um campo SQL antes opcional. | `2.0.0` |
| `MINOR` | Uma funcionalidade compatível é adicionada, como uma opção facultativa. Também se aplica ao anunciar a descontinuação de uma opção ainda disponível. | `1.1.0` |
| `PATCH` | Uma correção restabelece o comportamento documentado e preserva a compatibilidade, como corrigir uma contagem no relatório. | `1.0.1` |

Mantenha `Unreleased` como um resumo do que o usuário receberá em relação à
última versão publicada. Até a primeira release, descreva as funcionalidades
que estarão disponíveis na instalação inicial. Se uma funcionalidade mudar
durante a preparação, atualize a entrada existente. Se ela sair antes de
chegar a uma versão pública, retire a entrada. O Git preserva essas decisões.
Escolha entre **Adicionado**, **Alterado**, **Descontinuado**, **Removido**,
**Corrigido** e **Segurança** e omita categorias vazias. Para mudanças
incompatíveis, indique como adaptar a configuração, a consulta ou a automação.
[Histórico do projeto](CHANGELOG.md) · [Keep a Changelog 1.1.0](https://keepachangelog.com/pt-BR/1.1.0/).

No fechamento, mova as entradas para uma seção `## [X.Y.Z] - AAAA-MM-DD` com
a data da release. Mantenha `Unreleased` no topo e as versões em ordem da
mais recente para a mais antiga. Vincule a primeira versão à release
`vX.Y.Z` no GitHub e as seguintes à comparação entre as respectivas tags.
Atualize o link de `Unreleased` para comparar a última tag com `develop`.
Os artefatos de uma versão publicada são imutáveis. Uma correção recebe
uma nova versão.

### Git Flow e fechamento de versão

- **Desenvolvimento.** `develop` mantém a próxima versão em `-SNAPSHOT`.
  As funcionalidades entram por PR de `feature/*` para `develop`.
- **Release.** Abra `release/X.Y.Z` a partir de `develop`. Nela, ajuste
  a versão do POM raiz e a referência ao pai nos módulos, feche a seção da
  versão no changelog e gere os links de download. Rode o ensaio completo e
  abra um PR para `main`. Preserve a ancestralidade entre as branches de
  longa duração com merge commit. No fechamento, marque o commit integrado
  em `main` com `vX.Y.Z` e abra o PR de retorno de `main` para `develop`.
  Ajuste a versão de desenvolvimento para o próximo `-SNAPSHOT`.
  [Ensaio e publicação](README.md#publicação-pela-sti).
- **Correção urgente.** Abra `hotfix/<nome>` a partir de `main`. Prepare e
  teste a versão de correção, integre-a em `main`, marque o commit publicado
  e leve a correção a `develop` e a qualquer release em preparação.

### Suporte a outra família de bancos

Implemente `SourceDialect` no módulo `integrador-je-infrastructure-source`
e registre a seleção pela URL JDBC em `ComponentFactory` do módulo
`integrador-je-cli`. Cubra leitura em snapshot, parâmetros, aliases e
tipos retornados pelos dois SQLs com testes de integração no banco.
Para usar outra versão do driver de um banco já suportado, siga o
[guia de configuração](USAGE.md#usar-um-driver-jdbc-externo).

### Convenções

O projeto segue Conventional Commits.
Escreva a documentação e as mensagens de commit em português brasileiro. Use
inglês nos nomes de arquivos, diretórios e identificadores de código.

Não inclua credenciais, tokens, dados pessoais ou snapshots de dados nas
contribuições. Use as massas fictícias e os serviços locais de teste do projeto.
Os testes de qualidade não precisam de acesso ao JE ou a bancos institucionais.

Ao contribuir, envie apenas conteúdo que você tenha o direito de disponibilizar
sob a [licença MIT](LICENSE). Para relatar vulnerabilidades, siga a
[política de segurança](SECURITY.md).
