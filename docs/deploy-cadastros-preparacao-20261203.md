# Preparação do deploy autorizado — 03/12/2026

> Preparação concluída. Consulte o [resultado efetivo do deploy](deploy-cadastros-20261203.md).

O usuário autorizou o deploy no Render e no Vercel após a publicação dos
cadastros. O backend parte de `bba527c3efa688ac648b5075be52d8f4eacb652c`;
o frontend permanece em `4f7f1860811041967b8ad52c49550574ca517426`.

A consulta somente leitura ao banco `fleet_ui_preview` confirmou PostgreSQL
18.7, 29 migrations bem-sucedidas até V30 e nenhuma V31/V32/V33 aplicada.
Nenhuma migration remota foi executada durante a preparação.

## Sequência e implementações reaproveitadas

Os patches já preparados em `docs/backend/` do frontend foram incorporados ao
backend sem reconstrução das funcionalidades:

- `upstream-sync-20261202-fleet-import.patch`: API de importação, validação,
  confirmação transacional, template, relatórios e histórico; V31 aditiva.
  A tela correspondente já estava no frontend de integração. Publicar somente
  a tabela V31 deixaria essa tela sem os endpoints necessários.
- `upstream-sync-20261202-dynamic-assignments.patch`: provedor de vínculos por
  rotas/viagens e autorização de abastecimento por motorista, sem vínculo
  permanente entre pessoa e veículo. O contrato já é usado pelo frontend.

A sequência do artefato passa a ser **V30 → V31 → V32 → V33**. V1–V30 e as
V32/V33 publicadas em `bba527c` permanecem intactas. Não se usou `outOfOrder`,
`repair`, remoção de versões ou reescrita de histórico. A V31 mantém integralmente
o conteúdo SQL do patch original.

Foram ajustados somente os testes que combinam as entregas: contagens de
migrations, teste específico V30→V31 com target 31 e fixture de histórico de
abastecimento com alocação operacional válida. A execução ampla final passou
com **410 testes, zero falhas, erros ou ignorados**. O teste de importação cobre
rollback/idempotência; o de alocação cobre dez casos de vínculo e autorização.

Os runners de motoristas/documentos e veículos verificam o mesmo artefato com
API/PostgreSQL locais reais, incluindo reinício. O frontend não recebeu nova
implementação nesta preparação; suas validações anteriores permanecem aplicáveis
ao mesmo commit.

## Alvos e preservação

- Render: `srv-dbn0cg0u01pc73fpooqg`, workspace
  `tea-dbkhptm7bikc73a946p0`, repositório oficial backend, branch configurada
  `perf/staging-deploy-login-20261111`; autodeploy desligado. A referência de
  rollback é `dep-dc3pa6lg1s2s73cajal0`, código `76781d87`.
- Vercel: `prj_1rYgCg3ttNkG1cyavfNNqExJ2XrY`, equipe
  `team_II16KhaGXDOWMee9ptSCohpL`, aplicação `fsph-fleet-web-staging`.
  A referência de rollback é `dpl_7cdhq1NVZKJ1zc3ZNEWEq5JESpvy`.

O deploy deve usar o serviço e o banco existentes, com os parâmetros já
configurados. Primeiro publicar e validar o Render; depois, publicar o frontend
no projeto de staging existente da Vercel. A verificação remota deverá consultar
saúde, contratos, autenticação, cadastros, documentos e módulos anteriores, sem
criar registros de negócio no banco de staging.

Este arquivo registra preparação e testes. O estado `live`/`READY`, os novos IDs
de deployment e os resultados remotos devem ser confirmados após a publicação;
a autorização ou o aceite de um trigger não constituem sucesso do deploy.
