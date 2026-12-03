# Correções de cadastros, operação e SVO

## Base analisada e estratégia

Implementação feita sequencialmente nos checkouts locais da API e do frontend.
A `main` do frontend disponível continha infraestrutura, importação e relatórios;
as demais telas relatadas estavam distribuídas em branches remotas. Os componentes
demonstrativos de motorista/veículo e o roteamento da branch de atendimento SVO
foram inspecionados, mas não mesclados automaticamente. A consulta remota da API
falhou por autenticação SSH; a implementação usa os contratos do checkout local.

Ordem adotada: primeiro persistência e contratos; depois formulários reais e
permissões; por último validação de regressão e navegador. As alterações locais
preexistentes no README e em application.properties foram preservadas; o limite
do envio multipart foi ampliado de 6 para 31 MB para comportar os anexos.

## Entregas por ponto

| Ponto | Diagnóstico | Correção e critério de aceite |
| --- | --- | --- |
| 1. Motorista e documentos | Motorista dependia de usuário existente; CNH era cadastrada separadamente e sem arquivo. | `/motoristas` reúne usuário existente ou novo usuário, CNH e anexos. `POST /api/v1/drivers/registration` recebe multipart com JSON na parte `data`, arquivo opcional `cnh` e até cinco partes `documents`. Usuário, motorista, licença e arquivos são gravados na mesma transação. Arquivos ficam em BYTEA no PostgreSQL; falha de validação desfaz o cadastro. |
| 2. Veículo | API só recebia os campos básicos; tela do PR usava dados demonstrativos. | `/veiculos` permite criar/editar pela API, incluindo ano, combustível, categoria e observações. Consulta situação operacional e histórico de CRLV/licenciamento, seguro, IPVA; registra novas validades. Quilometragem regressiva continua bloqueada. Abastecimentos, manutenção e cartões permanecem em seus domínios próprios. |
| 3. Permissões | Matriz extensa com múltiplos perfis e caixas desconectadas. | `/permissoes` exibe um perfil por vez, busca por módulo/permissão, grupos expansíveis em colunas, contadores e indicação de alterações pendentes. Salva apenas o perfil selecionado e preserva permissões fora do filtro. ADMIN é somente leitura, conforme a regra da API. |
| 4. Transporte | Fluxo paralelo confundia o pedido de viagem; não há contrato correspondente na API principal. | Nenhuma tela ou item de navegação de transporte avulso foi adicionado. `/transporte/*` e `/transportes/*` redirecionam para `/solicitacoes`. |
| 5. Relatórios | Abertura em opção não implementada, catálogo reduzido, SVO exigindo permissões de frota, snapshots em memória. | Abertura seleciona um relatório utilizável conforme as permissões. Catálogo de Frotas inclui abastecimentos, disponibilidade, status, consumo e alertas de manutenção. Geral de Frotas não implementado fica desabilitado. Usuários com SVO_REQUESTS_READ consultam o Geral do SVO com indicadores de solicitações de óbito, sem exigir permissões de frota. Consultas são persistidas no PostgreSQL e os downloads verificam proprietário, setor, módulo, indicador e permissões atuais. |
| 6. Solicitação / análise | Componentes e ações eram equivalentes nos fluxos relatados. | `/solicitacoes` usa `/trip-requests/mine`, cria/edita/cancela pedidos próprios pendentes e acompanha o resultado. `/agendamentos` possui filas por etapa, aprovação/recusa e consulta de disponibilidade para reservar veículo e motorista. O acesso de gestão usa TRIP_REQUESTS_MANAGE. |
| 7. SVO | Faltavam entrada de solicitações, equipes e plantões; branch do atendimento usava fluxo de viagem comum. | `/svo/solicitacoes/nova`, `/svo/solicitacoes`, `/svo/triagem`, `/svo/equipes` e `/svo/plantoes` usam contratos do SVO. Equipes permitem gerenciar membros e situação; plantões permitem criar/editar/cancelar e consultar lacunas de cobertura. Triagem usa `/api/v1/svo/requests`, nunca `/trip-requests`. |

## Compatibilidade e limites

- Os endpoints antigos de motorista e licença continuam disponíveis.
- Criar usuário dentro do cadastro de motorista exige USERS_WRITE além de DRIVERS_WRITE.
  O perfil criado é sempre MOTORISTA. A lista de candidatos não exige a permissão
  ampla USERS_READ. A consulta de candidatos para equipes também possui acesso próprio.
- Anexos: PDF, PNG ou JPEG, com conferência da assinatura, no máximo 5 MB por arquivo;
  até cinco documentos adicionais no cadastro. Download autenticado como anexo, sem cache.
- Os snapshots de relatórios mantêm o prazo de 30 minutos. Reinício da aplicação
  não os apaga; depois de expirados, o usuário deve consultar novamente. A limpeza
  dos expirados ocorre durante a gravação de novas consultas.
- O Geral do SVO para perfis SVO apresenta triagem e solicitações por dia, com dados
  de óbito. A consolidação legada dos oito painéis permanece compatível para usuários
  com todas as permissões de frota exigidas anteriormente. Permissões de cada snapshot
  são revalidadas no download, inclusive após mudanças de perfil.
- Disponibilidade, consumo, manutenção e abastecimentos apresentados no catálogo
  de Frotas usam dados existentes da API; nenhuma informação financeira demonstrativa
  do PR foi gravada como cadastro do veículo.
- Não foram publicados deploys, alterados PRs remotos nem mescladas branches de homologação.
  Coletas/ordens não têm contrato de operação nesse checkout; o trabalho não cria um
  fluxo substituto de coletas. As telas já existentes no ambiente remoto devem ser
  preservadas ao integrar esta entrega à branch efetivamente implantada.

## Migrations e implantação

Aplicar a API antes de disponibilizar o novo frontend. O Flyway aplica:

1. `V26__create_driver_documents.sql`: anexos de motorista/CNH no PostgreSQL.
2. `V27__extend_vehicle_registration.sql`: campos complementares de veículo.
3. `V28__persist_report_snapshots.sql`: consultas de relatório persistentes.

Não há edição de migrations antigas nem necessidade de volume local para anexos
ou relatórios. O PostgreSQL precisa manter seus dados normalmente entre deploys.

## Validação

- API: suíte Maven com PostgreSQL isolado via Testcontainers. Inclui cadastro
  atômico, rollback por anexo inválido, vínculo de documento ao motorista,
  persistência dos novos campos de veículo, quilometragem regressiva, relatórios
  legados, SVO sem permissões de frota, expiração e bloqueio após perda de permissões.
- Reinício: novo controlador e nova instância de armazenamento recuperam do banco
  a mesma consulta e geram PDF e Excel; outro usuário e permissões reduzidas são rejeitados.
- Frontend: typecheck, build de produção, ESLint e Vitest. Testes de integração
  verificam separação dos fluxos, multipart único, salvamento de perfil e endpoint SVO.
- Chromium: testes de navegação em desktop e celular, ausência de erros de JavaScript
  e de transbordamento horizontal; envio de nova solicitação SVO e de plantão, além
  de interpretação das lacunas retornadas pela API. As respostas são simuladas nesses
  testes de interface; a persistência real é exercitada nos testes da API.
