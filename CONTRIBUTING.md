# Como contribuir

Contribuições para o Integrador JE CLI são bem-vindas. Antes de iniciar uma
alteração de maior alcance, descreva o problema e a solução proposta em uma
issue para facilitar a discussão com os mantenedores.

A STI/UFRN é responsável pela manutenção do projeto. Para contato institucional,
consulte o [site da STI/UFRN](https://sti.ufrn.br/).

## Desenvolvimento

1. Prepare os requisitos descritos no [README](README.md#desenvolvimento-local).
2. Crie uma branch a partir de `develop` para a alteração.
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

O projeto segue Git Flow, Conventional Commits e versionamento semântico.
Escreva a documentação e as mensagens de commit em português brasileiro. Use
inglês nos nomes de arquivos, diretórios e identificadores de código.

Não inclua credenciais, tokens, dados pessoais ou snapshots de dados nas
contribuições. Use as massas fictícias e os serviços locais de teste do projeto.
Os testes de qualidade não precisam de acesso ao JE ou a bancos institucionais.

Ao contribuir, envie apenas conteúdo que você tenha o direito de disponibilizar
sob a [licença MIT](LICENSE). Para relatar vulnerabilidades, siga a
[política de segurança](SECURITY.md).
