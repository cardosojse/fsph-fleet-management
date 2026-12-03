# Cadastro de motoristas e documentos privados

## Modelagem e decisões

A revisão considerou `Driver`, `User`, `DriverLicense`, as migrations V8/V9,
`docs/frontend-architecture.md`, `docs/requisitos-solicitacao-agendamento-viagens.md`
e o front-end consolidado em `.integration/unified-20261202`.

Antes desta alteração, o cadastro operacional aceitava somente `userId`; não
havia edição de motorista, perfil pessoal persistido nem anexos. Os três filtros
`/find/{...}` tinham o mesmo padrão de rota e alguns devolviam entidades, com risco
de exposição dos dados internos de usuário. Os novos filtros têm caminhos distintos
e todas as respostas usam DTOs.

O vínculo obrigatório continua sendo entre motorista e uma conta com perfil
`MOTORISTA`, associada a um setor. Veículos são atribuídos por viagem/operação,
sem coluna de veículo permanente no motorista.

O novo formulário reúne nome, CPF, telefone, matrícula, setor, e-mail, senha
inicial, número/categoria/validade da CNH e anexos. Nome, setor, e-mail e credenciais
satisfazem o contrato existente de contas. CPF é uma regra de entrada do novo
formulário, validado pelos dígitos verificadores; registros legados continuam
podendo ter CPF ausente. Telefone e matrícula são opcionais. CPF, matrícula
(ignorando caixa/espaços externos), e-mail e CNH vigente têm proteção contra
duplicidades, inclusive no banco. CNHs legadas com identificadores alfanuméricos
continuam aceitas. A data de emissão desconhecida permanece nula, sem inventar
uma data. CNH vencida pode ser registrada como informação histórica; a regra
operacional existente impede alocação sem habilitação válida até o retorno.

A documentação disponível não define uma lista institucional de anexos
obrigatórios. Por isso nenhum anexo foi tornado obrigatório. A lista permitida
pela implementação é CNH, identidade, comprovante de residência e comprovante
de vínculo; novos tipos devem ser incluídos explicitamente na API, migration e UI.

## API e transações

| Operação | Endpoint | Permissão |
| --- | --- | --- |
| Cadastro completo | `POST /api/v1/drivers/registration` | `DRIVERS_WRITE` + `USERS_WRITE` |
| Vincular conta existente | `POST /api/v1/drivers`, JSON `{ "userId": "..." }` | `DRIVERS_WRITE` |
| Listar/consultar | `GET /api/v1/drivers`, `GET /api/v1/drivers/{id}` | `DRIVERS_READ` |
| Editar perfil/CNH/situação | `PUT /api/v1/drivers/{id}` | `DRIVERS_WRITE` + `USERS_WRITE` |
| Desativar | `DELETE /api/v1/drivers/{id}` | `DRIVERS_WRITE` |
| Filtros | `GET /api/v1/drivers/find/active/{active}`, `/find/role/{role}`, `/find/sector/{sectorId}` | `DRIVERS_READ` |
| Histórico de CNHs | `GET /api/v1/drivers/{id}/licenses` | `DRIVERS_READ` |
| Listar/consultar anexos | `GET /api/v1/drivers/{id}/documents[/{documentId}]` | `DRIVERS_READ` |
| Anexar | `POST /api/v1/drivers/{id}/documents` | `DRIVERS_WRITE` |
| Atualizar anexo | `PUT /api/v1/drivers/{id}/documents/{documentId}` | `DRIVERS_WRITE` |
| Baixar versão | `GET /api/v1/drivers/{id}/documents/{documentId}/content` | `DRIVERS_READ` |

O cadastro completo usa `multipart/form-data`: parte `profile` com
`Content-Type: application/json`, partes repetidas `documents` e parâmetros
repetidos `documentTypes`, na mesma ordem. Até quatro anexos, um por tipo.
O perfil segue `RegisterDriverRequest`; o perfil de acesso criado é sempre
`MOTORISTA`. Conta, motorista, CNH e anexos são gravados na mesma transação.
Falhas de validação ou persistência não deixam cadastros incompletos.
Como esse fluxo cria uma conta, ele também exige a permissão existente
`USERS_WRITE`; o vínculo de uma conta já criada continua exigindo apenas
`DRIVERS_WRITE`.
O `PUT` completo também altera nome, e-mail e setor da conta vinculada e exige
ambas as permissões. CNHs, anexos e desativação mantêm suas permissões específicas
de motorista, sem exigir permissão administrativa de contas.

O upload posterior usa `type` e `file`; a substituição usa `file`. Os anexos
posteriores são salvos imediatamente por operação, com mensagem específica na
interface. A desativação é lógica, mantendo a conta e os IDs usados pelas viagens.
Reativação por `PUT` exige conta ativa com perfil `MOTORISTA`.

## Persistência e acesso

Flyway V32 adiciona o perfil sem invalidar registros existentes. V33 cria
`driver_documents` (metadados) e `driver_document_contents` (`bytea`). Migrations
anteriores permanecem intactas. Os arquivos acompanham a durabilidade e os backups
do PostgreSQL, inclusive em reinícios ou troca de instância da aplicação.

A integração parte do backend publicado `76781d87`. As migrations V25–V30 dos
módulos institucionais/SVO são preservadas, e V31 permanece reservada para a
importação de frota já preparada em outra funcionalidade. Nenhuma dessas migrations
é renomeada, reescrita ou substituída pelo cadastro de motoristas.

Não existem URLs públicas de arquivos. Downloads exigem autenticação e
`DRIVERS_READ`; escrita exige `DRIVERS_WRITE` e identifica o usuário responsável.
O backend verifica a associação entre documento e motorista, retornando 404 para
IDs de outro cadastro. O perfil `MOTORISTA`, sem essas permissões administrativas,
não obtém acesso aos anexos, nem mesmo por URL direta.

São aceitos PDF, JPEG e PNG de até 5 MiB, com extensão, MIME e assinatura
correspondentes; arquivo vazio ou com nome inválido é recusado. PDFs precisam de
cabeçalho e marcador final compatíveis. O limite multipart é 5 MiB por arquivo e
21 MiB por requisição; o limiar em memória evita uso do disco temporário nos
uploads aceitos. Não há dependência de filesystem da aplicação para persistência.
Downloads usam `Content-Disposition: attachment`, `nosniff`, cache privado e
`no-store`.

Cada atualização mantém bytes e metadados anteriores, com revisão, ID predecessor,
data e responsável. Lock no motorista e índices únicos garantem uma versão atual
por tipo mesmo com uploads concorrentes. Consultar metadados não carrega os bytes.
Mensagens de validação/duplicidade usam ProblemDetail; uploads acima do limite
recebem HTTP 413 com orientação em português.

## Verificação reproduzível

No Windows com PostgreSQL 18.7, Java 21 e dependências do front-end instaladas:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-drivers-local.ps1 -FrontendPath C:/caminho/do/frontend -PostgresBin C:/caminho/postgresql-18.7/pgsql/bin
```

O runner cria um cluster local descartável em porta livre, executa toda a suíte
Maven com Flyway e valida o navegador contra a API real. O cenário cadastra um
motorista com anexo pelo formulário, recarrega, edita, substitui documentos,
verifica versões e acesso indevido, encerra e reinicia a aplicação com o mesmo
banco, confere os bytes antigos e atuais e desativa pela interface. Logs e
capturas ficam em `.deploy-validation/drivers-local` dentro do front-end informado.
Não lê `.env.integration.local` nem acessa o banco remoto. Sem o runner, os testes
de integração continuam usando Testcontainers por padrão.

Os testes de serviço/MockMvc também cobrem CPF, matrícula, permissões, conteúdos
falsificados, tamanho, IDs alheios, concorrência, integridade e rollback de uma
falha tardia de gravação do documento.
