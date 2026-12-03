# Auditoria do cadastro de motoristas e documentos — 03/12/2026

> Registro histórico da auditoria anterior. As marcações de testes/commits
> pendentes abaixo descrevem aquela etapa. A publicação conjunta, os resultados
> atuais e as condições para deploy constam em
> [Publicação dos cadastros](publicacao-cadastros-20261203.md).
> As limitações institucionais e a ordem de migrations continuam explícitas.

## Estado deste relatório

**Auditoria em andamento. A revalidação final da entrega na base publicada e em PostgreSQL 18.7 está PENDENTE.** Este documento separa o que foi conferido por código e evidências existentes do que ainda depende da execução final. Os resultados iniciais de outra base não constituem aprovação da entrega atual nem do ambiente de staging.

Não foram autorizados merge, deploy ou aplicação de migrations no banco remoto. A consulta ao staging foi somente leitura. Este relatório não registra publicação da funcionalidade.

## Repositórios, branches e proveniência

| Componente | Repositório correto | Checkout local | Branch de trabalho | HEAD/base conferida | Commit da alteração |
| --- | --- | --- | --- | --- | --- |
| Backend da entrega auditada | `cardosojse/fsph-fleet-management` | `.integration/backend-driver-audit` | `fix/drivers-documents-20261203` | `76781d87c4d0ae589f11ed6517e9a85c80ecda9e` | **PENDENTE**; alterações de implementação ainda não commitadas no momento desta redação. |
| Frontend da entrega auditada | `BarbosaDev01/fsph-fleet-management-web-deploy` | `.integration/frontend-driver-audit` | `fix/drivers-documents-20261203` | `3703d00afa7daa418417f6a3ca6b14bd2c68ef47` | **PENDENTE**; registrar o commit efetivo após a revisão e os testes finais. |
| Checkout inicial de backend, usado na primeira implementação | `cardosojse/fsph-fleet-management` | Raiz original do workspace | `fix/vehicle-registration` | `2281d1f670ae95adb41833eba741b6a18ae30b39` | Não é a base final desta entrega. |

O backend foi portado para a base `76781d87` depois da identificação de que o checkout inicial estava atrás do backend publicado. O frontend operacional pertence ao repositório web indicado acima; o diretório `.integration/unified-20261202` foi usado na validação inicial e não substitui a identificação do checkout final.

Os HEADs desta tabela identificam bases conferidas, não commits novos da funcionalidade. Confirmar novamente branches, hashes, estado do working tree e arquivos incluídos antes de concluir a entrega. **Commit, push, merge e deploy não foram realizados por esta auditoria.**

## Matriz dos 13 pontos solicitados

Os estados abaixo não são intercambiáveis: **VERIFICADO** identifica evidência disponível; **VERIFICADO EM CÓDIGO / FINAL PENDENTE** identifica implementação inspecionada cuja execução final ainda falta; **NÃO PÔDE SER CONFIRMADO** identifica ausência de política ou informação institucional.

| Nº | Ponto solicitado | Constatação e evidência | Estado atual |
| --- | --- | --- | --- |
| 1 | Executar testes unitários, de integração e E2E, com aprovados, falhas e ignorados efetivos | A rodada inicial produziu 203 casos backend únicos, 316 testes frontend, 6 cenários de navegador com API simulada e 2 cenários com API/banco reais. Há detalhes e limites na seção de testes. A suíte final da base `76781d87`, após os ajustes de autorização e em PostgreSQL 18.7, ainda está sendo executada/preparada. | **INICIAL VERIFICADO; FINAL PENDENTE.** Não reutilizar as contagens iniciais como resultado final. |
| 2 | Validar a versão PostgreSQL do staging | SQL somente leitura retornou `18.7 (3190d2f)`, `server_version_num=180007`, banco `fleet_ui_preview` e `read_only=on`. Logs do serviço Render ativo também identificaram esse banco/versão; a correlação foi conferida pelo responsável principal. | **VERIFICADO** para o staging consultado. A reprodução local final em 18.7 continua **PENDENTE**. |
| 3 | Garantir transação entre usuário, motorista, CNH e documentos, sem órfãos | `DriverRegistrationService.register` valida todos os anexos e usa uma transação para criar conta, motorista, CNH, metadados e bytes. Os serviços participam da transação existente. A rodada inicial cobriu falha tardia de persistência e rollback sem conta/motorista residual. | **VERIFICADO EM CÓDIGO E NA RODADA INICIAL; FINAL PENDENTE.** |
| 4 | Usar persistência privada e durável | Arquivos em PostgreSQL `bytea`, com tabela de conteúdo separada dos metadados. Não há URL pública nem armazenamento persistente em disco temporário da aplicação. O teste real inicial verificou recarga e reinício usando o mesmo banco. | **VERIFICADO EM CÓDIGO E NA RODADA INICIAL; FINAL PENDENTE.** |
| 5 | Validar conteúdo, tamanho e formato | Limite de 5 MiB por arquivo, até quatro tipos distintos por cadastro, extensão/MIME/assinatura compatíveis, leitura limitada do stream, nome sanitizado e rejeição de arquivo vazio. PNG/JPEG têm verificação de cabeçalho legível em memória e marcador final. PDF tem cabeçalho e marcador final compatíveis. | **VERIFICADO EM CÓDIGO E NA RODADA INICIAL; FINAL PENDENTE.** Não equivale a autenticação institucional ou assinatura digital do documento. |
| 6 | Conferir permissões, perfis, instituição e setores | Cadastro completo e PUT que alteram conta exigem `DRIVERS_WRITE` e `USERS_WRITE`. Documentos exigem permissões de motorista. A frota possui escopo global documentado na base existente. Não foi localizada política institucional que determine restrição de documentos pessoais por setor/unidade. | Limites técnicos e correção de `USERS_WRITE`: **VERIFICADOS EM CÓDIGO; FINAL PENDENTE**. Política institucional por setor/unidade: **NÃO PÔDE SER CONFIRMADA**. |
| 7 | Conferir documentos obrigatórios conforme regras de negócio | Não foi localizada lista institucional de anexos obrigatórios. Todos os anexos permanecem opcionais. CNH, identidade, comprovante de residência e comprovante de vínculo são a lista técnica permitida pela implementação, sem comprovação de aprovação institucional dessa lista. | Implementação opcional: **VERIFICADA**. Obrigatoriedade e aprovação institucional: **NÃO PUDERAM SER CONFIRMADAS**. |
| 8 | Evitar conflitos de Flyway com o que está publicado | Os 29 scripts publicados entre V1 e V30 coincidem integralmente em nome e checksum; V11 não existe nessa história. A colisão da proposta inicial V25/V26 foi corrigida para V32/V33. V31 está proposta em outra funcionalidade e requer coordenação de ordem de publicação. | Checksums e ausência de colisão numérica: **VERIFICADOS**. Execução final do upgrade e ordem de entrega da V31: **PENDENTES**. |
| 9 | Trabalhar no repositório correto de frontend | Checkout de entrega identificado como `BarbosaDev01/fsph-fleet-management-web-deploy`, branch e base registradas acima. O formulário operacional utiliza API real; os testes simulados são identificados separadamente. | Proveniência: **VERIFICADA**. Testes, build e commit finais dessa cópia: **PENDENTES**. |
| 10 | Trabalhar no repositório correto de backend e preservar sua arquitetura | Checkout de entrega identificado como `cardosojse/fsph-fleet-management`, base publicada `76781d87`. A implementação usa controllers versionados, DTOs, serviços transacionais, repositories JPA e Flyway incrementais, sem substituir a árvore publicada pelos arquivos da base antiga. | Proveniência e estrutura: **VERIFICADAS**. Regressão final da base publicada: **PENDENTE**. |
| 11 | Informar repositórios, branches e commits com precisão | A tabela de proveniência separa as bases do backend/frontend e o checkout inicial. Ainda não havia commit novo da implementação no momento da redação. | Bases e branches: **VERIFICADAS**. Hashes finais e estado Git de entrega: **PENDENTES**. |
| 12 | Produzir evidências visuais de cadastro, upload, consulta e edição | A rodada inicial possui evidências históricas; não devem ser apresentadas como capturas finais do checkout de entrega. Uma nova rodada com 14 capturas está prevista pelo responsável principal. Arquivos, dimensões, conteúdo e revisão visual precisam ser registrados após a execução. | **FINAL PENDENTE.** Nenhuma captura nova é declarada concluída neste relatório. |
| 13 | Confirmar que funcionalidades anteriores continuam funcionando | A rodada inicial cobriu regressões, mas sua base não incluía todos os módulos do backend publicado. A entrega atual preserva migrations anteriores, permissões e APIs legadas por inspeção; os testes de upgrade cobrem dados e vínculos existentes. | Inspeção e rodada inicial: **VERIFICADAS COM ESSE LIMITE**. Regressão completa dos módulos publicados: **PENDENTE**. |

## Identificação do staging e comparação das migrations

A evidência SQL foi fornecida pelo responsável principal em `staging-version.csv` e `staging-flyway.csv`, exportados em uma sessão com `read_only=on`. O resultado de versão foi:

| Campo | Valor verificado |
| --- | --- |
| Banco consultado | `fleet_ui_preview` |
| `server_version` | `18.7 (3190d2f)` |
| `server_version_num` | `180007` |
| Modo da sessão | Somente leitura (`on`) |
| Corroboração do serviço | Logs do serviço Render ativo identificaram o mesmo banco PostgreSQL 18.7; a correlação foi feita pelo responsável principal. |

Esta auditoria independente recebeu os CSVs e não executou SQL remoto. Não foi necessário exportar valores de variáveis de ambiente. Credenciais, tokens e strings de conexão não fazem parte deste relatório.

Os checksums locais foram calculados com o próprio `org.flywaydb.core.internal.resolver.ChecksumCalculator.calculate`, usando `FileSystemResource` em UTF-8 do `flyway-core 12.4.0`. Não foi usada uma aproximação do algoritmo CRC32. A comparação abrangeu `version`, `script`, `checksum` e sucesso da migration:

| Verificação | Resultado |
| --- | --- |
| Linhas publicadas fornecidas | 29 |
| Scripts locais publicados até V30 | 29 |
| Coincidências completas | **29/29** |
| Diferenças | **0** |
| Versões locais até V30 ausentes da história fornecida | **0** |
| V11 | Ausente tanto da base publicada quanto da história fornecida. |
| Alteração de migrations V1–V30 por esta funcionalidade | Nenhuma encontrada no diff da base de entrega. |
| V32 proposta | `V32__add_driver_profile.sql`, checksum `-1876695831`. |
| V33 proposta | `V33__create_private_driver_documents.sql`, checksum `1417883754`. |

O JSON completo da comparação é `flyway-checksum-audit.json`. A cópia versionável de evidências está prevista para `docs/evidencias/motoristas-auditoria/`; confirmar a existência e a sanitização dessa cópia antes de fechar o relatório.

### Correção da colisão e dependência de ordem

Na proposta inicial, V25/V26 eram novas migrations de motorista. Na base publicada, V25 já é `seed_institutional_sectors` e V26 já é `create_svo_teams_shifts_and_audit_logs`. Essas versões não podem ser reaproveitadas ou substituídas. A base de entrega acrescenta somente V32/V33.

O patch de importação de frota já preparado no frontend utiliza `V31__create_fleet_import_runs.sql`. Não foi encontrada outra proposta V32/V33 nos patches inspecionados. Isso elimina colisão de números, mas **não resolve automaticamente a ordem de publicação**: publicar V32/V33 antes da funcionalidade V31 deixa esta última com versão inferior à corrente. É necessário coordenar a inclusão/ordem da V31 antes da publicação, ou renumerar uma funcionalidade que venha a ser entregue posteriormente. Não habilitar `outOfOrder` silenciosamente nem reparar/reescrever o histórico para contornar essa decisão.

A revisão estática encontrou estes testes de migration na base de entrega:

| Teste | Cobertura inspecionada | Execução final |
| --- | --- | --- |
| `StagingReleaseMigrationTests` | Banco vazio até V33; upgrade V25→V33; preservação de dados operacionais, checksums e matriz de permissões customizada. A comparação de drivers considera separadamente as novas colunas opcionais. | **PENDENTE** em PostgreSQL 18.7. |
| `DriverUpgradeMigrationTests` | Upgrade V30→V33 executando exatamente duas migrations; preservação de usuários, drivers, histórico de CNHs, veículos, rotas, checksums e permissões; novos campos nulos nos legados; tabelas de documentos vazias; V31 ausente. | **PENDENTE** em PostgreSQL 18.7. |

Esses testes não demonstram a execução futura de uma V31 acrescentada depois de V33; a decisão de ordem continua aberta.

## Cadastro, autorização e regras institucionais

O vínculo obrigatório preservado é entre `Driver` e uma conta `User` com perfil `MOTORISTA`, associada a um setor. A criação de motorista por conta existente continua disponível. Não foi acrescentado vínculo fixo entre motorista e veículo; a alocação continua nos recursos operacionais de viagem/rota.

O formulário completo reúne nome, CPF, telefone, matrícula, setor, e-mail, senha inicial e número/categoria/validade da CNH. Nome, e-mail, credenciais e setor decorrem do modelo de conta existente. O CPF obrigatório e validado no formulário novo é uma decisão desta implementação; o legado continua admitindo CPF ausente. Telefone e matrícula são opcionais. Não se afirma que esses níveis de obrigatoriedade tenham sido homologados pela instituição.

Duplicidades são verificadas no serviço e no banco: CPF, matrícula normalizada, e-mail sem distinção de caixa e CNH vigente. A data de emissão desconhecida permanece nula, sem fabricação de data. O cadastro de CNH vencida continua representando informação histórica; a elegibilidade operacional deve seguir as regras existentes da viagem/agendamento.

### Limites de autorização preservados

A auditoria encontrou e corrigiu um limite importante: criar uma conta nova ou alterar nome, e-mail e setor da conta vinculada não pode depender apenas de `DRIVERS_WRITE`. Na base de entrega, os dois endpoints abaixo exigem também `USERS_WRITE`:

| Operação | Permissões conferidas no código |
| --- | --- |
| `POST /api/v1/drivers/registration` | `DRIVERS_WRITE` e `USERS_WRITE`; conta criada sempre com perfil `MOTORISTA`. |
| `PUT /api/v1/drivers/{id}` | `DRIVERS_WRITE` e `USERS_WRITE`, pois também altera dados da conta. |
| `POST /api/v1/drivers` para vincular conta já existente | `DRIVERS_WRITE`; exige conta elegível e evita vínculo duplicado. |
| Listar/consultar motoristas, CNHs e anexos; baixar conteúdo | `DRIVERS_READ`. |
| Anexar/substituir documento; registrar CNH; desativar motorista | `DRIVERS_WRITE`. |

O serviço rejeita a edição de um motorista quando a conta vinculada deixou de ter perfil `MOTORISTA`, impedindo usar a edição de motorista para alterar uma conta promovida a perfil administrativo. A revisão do frontend também deve respeitar as duas permissões para cadastro/edição completos; sua execução final está pendente.

O ator de upload é obtido da sessão autenticada e persistido em `uploaded_by`, com FK para usuário. O cliente não escolhe esse responsável. Downloads são protegidos no backend. A busca de documento exige conjuntamente `documentId` e `driverId`; uma combinação de IDs de cadastros distintos retorna 404. Esse controle verifica pertencimento do documento ao motorista da URL e não deve ser descrito como restrição do leitor ao próprio setor.

### Escopo global existente e limites do que se pode concluir

As permissões administrativas de frota existentes têm escopo global nesta base: os cadastros de motorista não filtram implicitamente pelo setor do usuário autenticado. A documentação do frontend `docs/perfis-cadastro-acessos.md` descreve frota global para `GESTOR_FROTA`; `docs/lotacao-usuarios.md` registra que a Fundação precisa confirmar eventual supervisão por unidades antes de restringir o escopo. A matriz de permissões é por perfil, com preservação das concessões customizadas; lotação em um setor não concede novas permissões automaticamente.

O novo recurso de documentos usa esse mesmo limite técnico. Uma conta com `DRIVERS_READ` pode consultar documentos dos motoristas no escopo global autorizado por essa permissão; possuir `DRIVERS_WRITE` isoladamente não concede leitura dos arquivos. Usuários sem a permissão correspondente são bloqueados no servidor.

**Não foi localizada política institucional específica que confirme se documentos pessoais devem ser globais, limitados por setor, unidade, equipe ou responsabilidade individual.** Portanto, pode-se confirmar a coerência com a autorização técnica existente; não se pode declarar homologação institucional de acesso a dados pessoais por setor/instituição. A definição dessa política permanece pendente, sem criar uma regra fictícia no frontend.

### Anexos permitidos e obrigatoriedade

A lista técnica permitida é `CNH`, `IDENTIDADE`, `COMPROVANTE_RESIDENCIA` e `COMPROVANTE_VINCULO`. Não foi localizada documentação operacional que aprove formalmente essa lista ou determine quais anexos são obrigatórios em cada situação. Todos continuam opcionais. A existência da CNH cadastral exigida para elegibilidade operacional não comprova que uma imagem da CNH seja um anexo institucional obrigatório.

Assim, a implementação opcional é verificável; a obrigatoriedade institucional **não pôde ser confirmada**. Novos tipos e eventual exigência de anexos devem ser definidos explicitamente pela instituição e refletidos de forma consistente na API, banco e interface. Este relatório não cria tais regras.

## Documentos privados, validação e transações

`driver_documents` guarda somente metadados. `driver_document_contents` guarda o conteúdo PostgreSQL `bytea`, ligado por FK ao documento. Metadados e arquivo são gravados na mesma transação e acompanhados pelos mesmos mecanismos de durabilidade e backup do banco. Nenhum conteúdo binário nem senha integra o DTO de resposta de motorista/documentos.

Uploads aceitos ficam em memória até sua gravação no PostgreSQL. A configuração multipart é de 5 MiB por arquivo e 21 MiB por requisição, com limiar em memória de 5 MiB. A aplicação não depende do sistema de arquivos temporário para manter documentos após reinício ou substituição de instância.

O serviço verifica arquivos vazios, extensão, MIME, assinatura e tamanho efetivo por leitura limitada do stream. Cada cadastro aceita no máximo quatro arquivos, um de cada tipo. O nome é reduzido ao basename e sanitizado antes de persistir/enviar cabeçalhos. PNG e JPEG são identificados por leitor `ImageIO` com dimensões positivas, usando explicitamente `MemoryCacheImageInputStream`; não há cache em disco nem decodificação integral do raster para essa validação. PNG exige marcador IEND terminal; JPEG exige EOI; PDF exige cabeçalho `%PDF-` e marcador final compatível. Essas verificações não comprovam autenticidade, conteúdo institucional, assinatura digital ou veracidade do documento.

O download usa rota autenticada, sem URL pública, com `Content-Disposition: attachment`, `X-Content-Type-Options: nosniff`, cache privado e `no-store`. O frontend obtém o arquivo por requisição autenticada antes de oferecer o download.

Cada substituição cria outro registro e preserva os bytes e metadados anteriores, com revisão, predecessor, data e responsável. Um lock pessimista no motorista serializa atualizações, e um índice único parcial garante somente uma versão `ACTIVE` por motorista/tipo. Atualizar uma versão já substituída é rejeitado. A desativação do motorista é lógica e mantém seu ID, o histórico de habilitações/documentos e referências das operações anteriores.

O cadastro completo valida todos os anexos antes de criar a conta. A transação externa de `DriverRegistrationService` inclui usuário, motorista, CNH e anexos; nenhum serviço usa uma transação independente para confirmar parte desse cadastro. A falha de persistência de metadados ou conteúdo deve reverter todas essas gravações. A evidência inicial de rollback tardio existe; sua reexecução na base final e PostgreSQL 18.7 está pendente.

## Testes: resultados iniciais e execução final

### Rodada inicial, sem valor de aprovação da base final

Os resultados abaixo são históricos da implementação inicial e de seu checkout de frontend. O ambiente PostgreSQL local inicial era **18.4**. A base backend inicial não correspondia à base publicada `76781d87`, e os limites de `USERS_WRITE` ainda passaram por ajuste depois dessa rodada. Portanto, as contagens não podem ser utilizadas como aprovação final de staging ou da entrega portada.

| Camada | Evidência inicial efetiva | Resultado inicial | Limite |
| --- | --- | --- | --- |
| Backend unitário/integração | Suíte ampla: 202 aprovados; execução posterior de 9 casos: 8 repetidos e 1 novo. XMLs consolidados: 203 casos únicos em 40 arquivos de relatório. | **203 únicos aprovados; 0 falhas, 0 erros, 0 ignorados** nos relatórios finais daquela base. | Não foi uma única execução ampla com 203 casos; não cobre a base publicada completa nem os ajustes finais posteriores. |
| Frontend unitário/componente/API | 279 testes em 39 arquivos de regressão por processo isolado; mais 37 testes afetados em 6 arquivos. | **316 aprovados em 45 arquivos**, sem falhas ou testes ignorados na evidência inicial consolidada. | As execuções foram por arquivo para evitar travamento do processo combinado; alterações posteriores de autorização exigem revalidação. |
| Navegador com API simulada | Dois fluxos, em 1440, 768 e 390 px; seis cenários informados pela execução do agente frontend. | **6 aprovados** na rodada inicial. | API interceptada; não prova persistência real. Não usar o HTML antigo de `playwright-report` como evidência desta rodada. |
| Navegador com API e banco reais | JSONs `browser-create-results.json` e `browser-restart-results.json` do runner inicial. | **2 aprovados; 0 inesperados, 0 instáveis, 0 ignorados**. | Banco local PostgreSQL 18.4 e base antiga. Comprovou o percurso inicial de gravação/recarga/reinício, não a versão final publicada. |

O arquivo `ReportsIntegration.test.tsx` passou isoladamente com 24/24 casos. Falhas/timeouts observados na tentativa combinada não foram tratados como aprovação; o resultado utilizado foi o da reexecução isolada. Isso não dispensa nova execução quando o código ou a base mudam.

### Rodada final da entrega na base publicada

**PENDENTE DE ATUALIZAÇÃO PELO RESPONSÁVEL PRINCIPAL.** Preencher somente com os relatórios efetivamente produzidos pela cópia final, após os ajustes de permissão, usando PostgreSQL local 18.7. Não copiar números da tabela inicial.

| Verificação final | Base/ambiente a registrar | Aprovados | Falhas/erros | Ignorados | Evidência e estado |
| --- | --- | --- | --- | --- | --- |
| Backend completo | Base `76781d87` + alterações finais; PostgreSQL 18.7 | **PENDENTE** | **PENDENTE** | **PENDENTE** | Registrar comando, log e relatórios Surefire finais. |
| Migração de banco vazio e upgrades V25/V30→V33 | Mesmo banco isolado 18.7 | **PENDENTE** | **PENDENTE** | **PENDENTE** | Incluir `StagingReleaseMigrationTests` e `DriverUpgradeMigrationTests`. |
| Frontend final | Checkout `.integration/frontend-driver-audit`, base/commit final | **PENDENTE** | **PENDENTE** | **PENDENTE** | Registrar Vitest por arquivo ou estratégia efetivamente usada, sem dupla contagem. |
| Navegador com API simulada | Checkout final e browsers/larguras usados | **PENDENTE** | **PENDENTE** | **PENDENTE** | Identificar claramente a simulação. |
| Navegador com API e banco reais | Backend final + frontend final + PostgreSQL 18.7 | **PENDENTE** | **PENDENTE** | **PENDENTE** | Comprovar cadastro, upload, consulta, edição, autorização, reinício e desativação. |
| Qualidade frontend | Typecheck, lint, formatação e build finais | **PENDENTE** | **PENDENTE** | Não se aplica | Registrar somente comandos e resultados atuais. |
| Regressão dos módulos já publicados | Mesma base final, incluindo SVO, equipes/plantões, cartões, relatórios, viagens e cadastros | **PENDENTE** | **PENDENTE** | **PENDENTE** | Distinguir cobertura automatizada de conferência manual. |

## Evidências visuais e artefatos

Destino previsto no repositório backend: `docs/evidencias/motoristas-auditoria/`. O responsável principal copiará os artefatos sanitizados. Até a cópia, os nomes abaixo identificam evidências locais de origem; não significam que os arquivos já estejam versionados nesse destino.

| Artefato | Origem/estado conhecido | Destino de evidência previsto |
| --- | --- | --- |
| História Flyway somente leitura | `.integration/driver-audit-evidence/staging-flyway.csv`; 29 linhas conferidas. | `evidencias/motoristas-auditoria/staging-flyway.csv` — confirmar cópia. |
| Versão PostgreSQL | `.integration/driver-audit-evidence/staging-version.csv`; staging 18.7, sessão somente leitura. | `evidencias/motoristas-auditoria/staging-version.csv` — confirmar cópia. |
| Comparação de checksums | `.integration/driver-audit-evidence/flyway-checksum-audit.json`; 29/29 coincidentes. | `evidencias/motoristas-auditoria/flyway-checksum-audit.json` — confirmar cópia. |
| Corroboração por logs do provedor | Conferida pelo responsável principal; exportação sanitizada ainda precisa ser vinculada ao relatório. | **PENDENTE**: indicar arquivo, data e serviço sem segredos. |
| Relatórios e logs dos testes finais | Ainda em execução/preparação. | **PENDENTE**: registrar nomes e copiar os relatórios finais. |
| Capturas finais | Rodada de 14 capturas prevista; nenhuma é declarada final neste documento. | **PENDENTE**: registrar os 14 arquivos efetivos e a revisão visual. |

As evidências visuais finais devem cobrir os quatro estados solicitados e identificar a base/ambiente observado:

| Estado exigido | O que deve ficar verificável | Evidência final |
| --- | --- | --- |
| Cadastro | Formulário operacional, dados pessoais/profissionais e mensagens de validação/sucesso. | **PENDENTE**: nome(s) da(s) captura(s), viewport e revisão. |
| Upload | Seção de documentos, arquivo selecionado/salvo e validação de formato/tamanho. | **PENDENTE**: nome(s) da(s) captura(s), viewport e revisão. |
| Consulta | Dados persistidos e lista/histórico de documentos após recarga; separar evidência de reinício quando aplicável. | **PENDENTE**: nome(s) da(s) captura(s), viewport e revisão. |
| Edição | Atualização de perfil e/ou documento, com mensagem de sucesso e preservação de versão anterior. | **PENDENTE**: nome(s) da(s) captura(s), viewport e revisão. |

Não incluir senhas, tokens, cookies, strings de conexão, arquivos pessoais reais ou dados de produção nos artefatos. As capturas e fixtures devem identificar dados sintéticos. Esta orientação é de sanitização das evidências; não constitui execução de uma nova política institucional de retenção documental.

## Pendências para concluir a auditoria

1. Concluir os testes da cópia final do backend/frontend com PostgreSQL 18.7, registrar contagens efetivas sem duplicar reexecuções e substituir as marcações **PENDENTE** correspondentes.
2. Capturar e revisar as 14 evidências visuais finais; vincular cadastro, upload, consulta e edição aos arquivos corretos.
3. Copiar os CSVs, JSON de checksums, logs sanitizados e relatórios finais para `docs/evidencias/motoristas-auditoria/` e conferir os caminhos.
4. Registrar commits finais por repositório e confirmar o escopo Git, sem confundir HEAD de base com commit de implementação.
5. Coordenar a ordem de entrega da V31 proposta com V32/V33 antes de qualquer publicação futura. Nenhuma migration remota foi aplicada nesta auditoria.
6. Manter como **não confirmadas** as decisões institucionais sobre anexos obrigatórios, aprovação dos tipos documentais e escopo de acesso por setor/unidade até existir evidência operacional explícita.

Enquanto essas pendências existirem, este documento registra uma auditoria técnica parcial com evidências identificadas. Não registra homologação institucional, aprovação final da base de staging ou autorização para merge/deploy.
