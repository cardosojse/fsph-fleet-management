# Deploy de motoristas, documentos e veículos — 03/12/2026

Atualização autorizada pelo usuário e concluída no ambiente de staging existente.
O Render foi publicado e validado antes de promover o frontend ao domínio da
Vercel. O target `production` abaixo é o ambiente do projeto de staging.

| Componente      | Código efetivamente publicado              | Deployment                         | Resultado                                          |
| --------------- | ------------------------------------------ | ---------------------------------- | -------------------------------------------------- |
| Backend Render  | `990e9b28beecc93512a191ee231b95ea18655842` | `dep-dc8ugggm7kps73ebgosg`         | `live`, health `UP`                                |
| Frontend Vercel | `4f7f1860811041967b8ad52c49550574ca517426` | `dpl_ERojCU8YPC15Bs2hYbbvXFQ36UGV` | `READY`, promovido e confirmado pelo alias público |

- Aplicação: <https://fsph-fleet-web-staging.vercel.app>
- API: <https://fsph-fleet-api-staging.onrender.com>
- Render: serviço `srv-dbn0cg0u01pc73fpooqg`, workspace `tea-dbkhptm7bikc73a946p0`.
- Vercel: projeto `prj_1rYgCg3ttNkG1cyavfNNqExJ2XrY`, equipe `team_II16KhaGXDOWMee9ptSCohpL`.
- Backend: `cardosojse/fsph-fleet-management`, branches
  `integracao-staging-backend-20261125` e `perf/staging-deploy-login-20261111`.
- Frontend: `BarbosaDev01/fsph-fleet-management-web-deploy`, branch
  `integration/staging-live-sync-20261203`.

O SHA do frontend foi confirmado nos metadados do novo deployment e a consulta
do alias resolveu exatamente para esse deployment. O alias público retornou
HTTP 200 e o bundle `index-Bf1iGs9i.js`; o chunk de sessão contém a origem da API
existente. O artefato foi preparado sem domínio e promovido sem novo build.

## Compatibilidade e migrations

O backend inclui o cadastro de `bba527c` e os patches já preparados de importação
de frota e alocação dinâmica. Isso fornece os endpoints da tela de importação já
presente no frontend e resolve a sequência pendente, sem reconstruir as
implementações existentes. Os ajustes de integração constam em
[Preparação do deploy](https://github.com/cardosojse/fsph-fleet-management/blob/990e9b28beecc93512a191ee231b95ea18655842/docs/deploy-cadastros-preparacao-20261203.md).

A consulta ao PostgreSQL 18.7 foi somente leitura durante a preparação e a
verificação. O Flyway da aplicação executou, na ordem:

| Versão | Script                                     | Checksum      | Sucesso |
| ------ | ------------------------------------------ | ------------- | ------- |
| 31     | `V31__create_fleet_import_runs.sql`        | `-621777977`  | Sim     |
| 32     | `V32__add_driver_profile.sql`              | `-1876695831` | Sim     |
| 33     | `V33__create_private_driver_documents.sql` | `1417883754`  | Sim     |

As 29 migrations anteriores até V30, sem V11 nessa história, não foram
reescritas. Não houve `outOfOrder`, `repair`, limpeza de schema ou remoção de
dados. As contagens das 11 tabelas de negócio conferidas antes/depois não
apresentaram diferenças. Isso não constitui comparação de todas as colunas de
todos os registros remotos.

## Validação

- Backend integrado: **410 testes em 80 classes**, zero falhas, erros ou
  ignorados. Também passou o [CI com PostgreSQL 18.7](https://github.com/cardosojse/fsph-fleet-management/actions/runs/47213692145).
- Motoristas/documentos e veículos: **quatro cenários locais com API e banco
  reais**, incluindo reinício, aprovados novamente no backend integrado.
- Frontend: o mesmo SHA anteriormente validado com **349 testes**, lint,
  TypeScript, build e formatação; regressão de interface com **39 aprovados e
  15 condicionais ignorados**. Essas suítes não foram repetidas sem mudança de código.
- API publicada: **19 verificações aprovadas**, incluindo saúde, identidade,
  setores, usuários, cadastros, CNHs/documentos, solicitações, rotas,
  transportes, abastecimentos, cartões e importação/template. Leituras
  autenticadas retornaram 200; os dois controles sem sessão retornaram 401.
  O OpenAPI publicado contém 132 caminhos e os contratos novos esperados.
- Navegador no alias real, sem interceptação: **um cenário aprovado em 47,5 s**,
  com login, formulários sem salvar, consultas, documentos, navegação dos módulos,
  recarga, viewports 390/768/1440 e logout com revogação do JWT. Nenhum erro
  JavaScript ou resposta 5xx foi observado pelo cenário. Não foram criados
  registros de negócio no staging para esse teste.
- Nenhum log de erro Render na janela 22:12:22Z–22:16:02Z; nenhuma saída de
  runtime Vercel de nível error/fatal na janela consultada após o novo build.
  Essas observações não representam monitoramento contínuo.

O build local da ferramenta Vercel encontrou uma restrição de symlink do
Windows; o build final foi realizado com sucesso na Vercel, sem alteração no
código da aplicação ou desativação da proteção. O serviço, projeto, banco,
CORS, domínios e credenciais existentes foram preservados. O Render permanece
com deploy automático desligado.

Evidência sanitizada: [deploy-cadastros-20261203.json](evidencias/deploy-cadastros-20261203.json).
Logs completos e credenciais permanecem fora do versionamento.

## Referências de rollback

- Render anterior: `dep-dc3pa6lg1s2s73cajal0`, código `76781d87`.
- Vercel anterior: `dpl_7cdhq1NVZKJ1zc3ZNEWEq5JESpvy`.

Não foi necessário rollback. Um retorno de código não reverte as migrations
aditivas nem autoriza apagar tabelas, colunas ou documentos persistidos.
