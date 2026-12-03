# Publicação dos cadastros e preparação Render/Vercel — 03/12/2026

> O deploy foi autorizado posteriormente pelo usuário. A sequência V31–V33 e os
> patches existentes necessários ao frontend foram reunidos conforme
> [Preparação do deploy autorizado](deploy-cadastros-preparacao-20261203.md).
> A publicação foi concluída e validada em
> [Deploy de motoristas, documentos e veículos](deploy-cadastros-20261203.md).
> O restante deste documento preserva o registro da publicação Git anterior.

## Escopo e proveniência

As implementações existentes de motoristas, documentos privados e veículos foram
reunidas sem substituir a árvore operacional de staging. Nenhum deploy está
autorizado por este registro. O estado GitHub e o estado dos provedores são
entregas distintas.

| Componente | Repositório                                                                                                       | Base da publicação                                                                                                 | Branch de integração                     |
| ---------- | ----------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ | ---------------------------------------- |
| Backend    | [cardosojse/fsph-fleet-management](https://github.com/cardosojse/fsph-fleet-management)                           | `c28a6931d973c8dec824811dd974c304cae50654`, descendente do publicado `76781d87` com somente documentação adicional | `integracao-staging-backend-20261125`    |
| Frontend   | [BarbosaDev01/fsph-fleet-management-web-deploy](https://github.com/BarbosaDev01/fsph-fleet-management-web-deploy) | `3703d00afa7daa418417f6a3ca6b14bd2c68ef47`                                                                         | `integration/staging-live-sync-20261203` |

Antes desta publicação, as correções eram arquivos modificados ou não rastreados;
não havia commits de cadastro aguardando push nessas duas bases. O único commit
de desenvolvimento sem referência remota encontrado no repositório backend,
`97d9d928c2aab17f30fcf7760ff727ce6a558725`, trata de atribuição de usuários em
viagens e não foi incluído. O stash de arquitetura de rotas foi preservado.

Origens locais inspecionadas:

- Backend inicial: raiz `fsph-fleet-management-integration`, branch
  `fix/vehicle-registration`, base antiga `2281d1f`.
- Backend auditado: `.integration/backend-driver-audit`, branch
  `fix/drivers-documents-20261203`; motoristas já adaptados à base publicada,
  incluindo autorização de contas e migrations V32/V33.
- Frontend completo: `.integration/unified-20261202`, branch
  `fix/vehicle-registration`; recebeu também os ajustes de autorização já
  existentes em `.integration/frontend-driver-audit`.
- As cópias antigas e os demais rascunhos de integração foram preservados.
  Não se fez limpeza, reset, rebase ou force push.

O inventário versionado em `evidencias/publicacao-cadastros-20261203/arquivos.json`
relaciona os arquivos da entrega por repositório. Arquivos `.env`, credenciais,
clusters PostgreSQL e artefatos de build/navegador não integram os commits.

## Preservação operacional

Motoristas: cadastro transacional de conta, perfil, CNH e anexos; edição,
desativação lógica e vínculo de usuário existente preservado. Criar/editar uma
conta requer `USERS_WRITE` além de `DRIVERS_WRITE`. Documentos mantêm permissões
próprias, histórico, download autenticado e armazenamento em PostgreSQL.

Veículos: validação de placa e números, setor opcional, mensagens de duplicidade,
edição com lock, quilometragem sem regressão e bloqueio operacional por manutenção.
Os registros `VEHICLE_CREATED`, `VEHICLE_UPDATED` e `VEHICLE_DEACTIVATED` de staging
foram preservados ao incorporar os trechos locais de `VehicleService`.

As migrations anteriores V1–V30 permanecem sem alteração. Não foram substituídos
os módulos de viagens, rotas, solicitações, manutenção, abastecimentos, cartões,
SVO, relatórios, autenticação ou permissões pelos arquivos da base antiga.

## Validação desta entrega

| Verificação                                                    | Resultado final                                                                                        |
| -------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| Backend completo, Maven `-B package`                           | **384 testes, 75 classes; 0 falhas, 0 erros, 0 ignorados**                                             |
| Frontend, Vitest com Node 24                                   | **349 testes em 47 arquivos; todos aprovados**                                                         |
| Interface, Playwright completo                                 | **39 aprovados, 15 condicionais ignorados; 0 falhas**                                                  |
| Motoristas/documentos, navegador → API → PostgreSQL real local | **2 cenários aprovados**, incluindo reinício e versões dos arquivos                                    |
| Veículos, navegador → API → PostgreSQL real local              | **2 cenários aprovados**, incluindo recarga, edição, duplicidade, disponibilidade e reinício           |
| ESLint, TypeScript, build e formatação do frontend             | Aprovados; build informa o aviso existente de chunk maior que 500 kB                                   |
| Migrations                                                     | Banco vazio e upgrades V25/V30 → V33 aprovados; dados, checksums e permissões customizadas preservados |

Ambiente executado: Java 21.0.12.1, Node 24.23.0 e PostgreSQL **18.4** em
loopback, com clusters descartáveis e sem carregar `.env.integration.local`.
Os testes usam o mesmo major 18 do staging; **não se afirma execução local na
revisão exata 18.7 do servidor**. Os runners encerraram os processos e os clusters
criados. Nenhum teste desta rodada escreveu no staging.

A integração exigiu ajustar a fixture de `VehicleResponse` do relatório e criar
um ator persistido nos testes de veículos para respeitar a FK da auditoria. A
rodada intermediária teve sete falhas dessa fixture; a execução completa final
foi verde. A regressão de interface revelou duas expectativas antigas:
`/analise-viagens` e a rota operacional de cartões já existente. Os testes foram
atualizados sem alterar essas funcionalidades; a reexecução focada de sete
cenários e a execução completa final passaram.

Os 15 testes ignorados na suíte genérica exigem ambientes ou runners específicos;
os quatro cenários reais desta entrega foram executados separadamente pelos
runners abaixo. Não se declara execução dos demais cenários condicionais.

Comandos principais, no respectivo checkout:

```powershell
# Backend; FrontendPath aponta para o checkout frontend desta entrega.
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-drivers-local.ps1 -FrontendPath C:/caminho/frontend
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-vehicles-local.ps1 -FrontendPath C:/caminho/frontend -SkipBackendTests
# Frontend com Node 24 no PATH.
node node_modules/vitest/vitest.mjs run --maxWorkers=2
pnpm lint
pnpm build
pnpm format:check
node node_modules/@playwright/test/cli.js test --workers=2
```

O segundo runner reutiliza a cobertura da suíte completa, construindo um novo
JAR dos mesmos fontes para o fluxo de veículos. O resumo das 75 classes está em
`evidencias/publicacao-cadastros-20261203/backend-tests.json`; o resumo conjunto
está em `resultados.json` no mesmo diretório. Os logs completos e dados sintéticos
permanecem nas pastas ignoradas dos runners. Foram produzidas 14 capturas de
motoristas; as amostras de detalhe desktop e documento atualizado mobile foram
inspecionadas nesta tarefa.

## Atualização conjunta preparada, sem execução

Consulta direta aos provedores nesta tarefa:

- Render: serviço `srv-dbn0cg0u01pc73fpooqg`, `fsph-fleet-api-staging`, repositório
  oficial backend, branch configurada `perf/staging-deploy-login-20261111`,
  `autoDeploy=no`, `autoDeployTrigger=off`, previews desligados. Deployment ativo
  `dep-dc3pa6lg1s2s73cajal0`, `live`, SHA
  `76781d87c4d0ae589f11ed6517e9a85c80ecda9e`.
- Vercel: projeto `prj_1rYgCg3ttNkG1cyavfNNqExJ2XrY`, `fsph-fleet-web-staging`,
  equipe `team_II16KhaGXDOWMee9ptSCohpL`, deployment
  `dpl_7cdhq1NVZKJ1zc3ZNEWEq5JESpvy`, `READY`, `production`, origem CLI, sem SHA Git
  nos metadados. A equivalência histórica de conteúdo é `e7cf9bf`, conforme
  `base-staging-verificada-20261203.md` no frontend. O `vercel.json` mantém
  `git.deploymentEnabled=false`.

Após autorização explícita para deploy:

1. Fixar os dois SHAs desta entrega a partir das branches de integração, conferir
   novamente os deployments ativos, os parâmetros existentes e o histórico Flyway
   remoto em modo somente leitura.
2. Resolver a sequência de migrations: a V31 de importação de frota continua em
   patch separado no frontend. Deve entrar antes de V32/V33 em uma release que
   inclua a importação; alternativamente, uma futura importação ainda não aplicada
   precisa de versão posterior. Não ativar `outOfOrder`, usar `repair` ou editar
   migrations já aplicadas para contornar a ordem.
3. Gerar o backend do SHA aprovado, preservar o serviço/banco/configuração atuais
   e publicar primeiro no Render. Validar `/actuator/health`, Flyway e os contratos
   de cadastro, edição, autorização e documentos antes de avançar.
4. Gerar o frontend do SHA aprovado com as variáveis existentes do projeto de
   staging, API apontando ao mesmo Render e demonstrações desabilitadas. Publicar
   na Vercel somente depois da validação do backend.
5. Validar login, motoristas, upload/download/substituição, veículos, setores,
   permissões e os módulos operacionais. Não registrar homologação remota apenas
   com base nos testes locais.

Rollback: restaurar o deployment Vercel acima e o código Render `76781d87`,
preservando os dados. As migrations são aditivas; rollback de código não deve
apagar as novas tabelas ou colunas nem executar Flyway clean/repair. Confirmar
compatibilidade e novos dados antes da reversão.

Nenhuma branch configurada dos provedores, variável de ambiente, banco remoto,
serviço, domínio ou deployment foi alterado nesta publicação Git.
