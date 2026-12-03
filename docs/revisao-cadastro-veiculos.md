# Cadastro de veículos

## Modelo e contrato

A revisão considera `Vehicle`, `Sector`, os DTOs de criação/edição, as migrations
V6/V7/V14, os requisitos de manutenção e agendamento e a interface operacional em
`.integration/unified-20261202`. As fontes antigas do formulário demonstrativo
permanecem isoladas; as rotas `/veiculos` e os aliases antigos em
`/demonstracoes/frota/veiculos` utilizam o cadastro persistido na API.

Os campos persistidos no cadastro são placa, modelo, capacidade total, tipo de
uso, quilometragem atual e setor responsável opcional. A capacidade inclui um
assento para o condutor; agendamentos consideram `capacity - 1` vagas para
passageiros. Setores e superintendências utilizam o cadastro de `Sector`; não há
entidade ou regra adicional de hierarquia na modelagem disponível. A API aceita
`sectorId` de um setor existente ou `null` para frota sem lotação específica.

A documentação local não estabelece ano, combustível, categoria, RENAVAM,
chassi, seguro ou CRLV como campos obrigatórios deste cadastro. Não foram
introduzidas exigências com base nos campos fictícios do protótipo. Documentos
reais continuam sendo registrados pelo sub-recurso de documentos do veículo.

O contrato legado admite placas de 7 a 10 caracteres alfanuméricos. API e
formulário aceitam hífen opcional depois do terceiro caractere, retiram espaços
externos e persistem a placa em maiúsculas sem hífen. Placas brasileiras antigas
e Mercosul estão incluídas. Não foi imposta uma regra exclusivamente brasileira
que invalidasse identificadores legados aceitos pelo banco.

## Validação e persistência

- Placa, modelo (até 150 caracteres), tipo de uso (até 50 caracteres), capacidade
  inteira positiva e quilometragem inteira não negativa são obrigatórios.
- A edição não permite reduzir a quilometragem nem alterar veículo inativo.
- Placas não podem ser reutilizadas, inclusive depois de desativação. O índice
  único `ux_vehicles_plate_normalized` protege também requisições concorrentes;
  o serviço converte essa violação em conflito de placa com mensagem específica.
- As validações do serviço também se aplicam a chamadas internas que não passam
  pelos DTOs HTTP. Os DTOs fornecem mensagens em português e campos em
  `ProblemDetail.violations` para apresentação no formulário.
- Edição, desativação e alocações utilizam o bloqueio do veículo para serializar
  alterações operacionais. A resposta inclui `sectorName` para consulta mesmo
  sem permissão de leitura da lista administrativa de setores.

Não foi necessária uma nova migration: V6 já contém os campos, chaves,
validações de valores e índice único; V14 acrescenta `in_maintenance`. Nenhuma
migration aplicada foi reescrita.

## Situação e histórico

Um veículo novo começa ativo e fora de manutenção. A disponibilidade operacional
é `active && !inMaintenance`; a disponibilidade por período ainda considera
reservas e conflitos nos fluxos específicos de agendamento/viagem. O cadastro
não substitui essas consultas temporais.

A manutenção é controlada pelos registros de manutenção, e a desativação usa
`DELETE /api/v1/vehicles/{id}` como operação lógica. Veículos em manutenção não
podem ser desativados. Criação, reagendamento e início de rotas, início de viagens
e aprovação/agendamento de solicitações respeitam o bloqueio de manutenção.

Os IDs e as linhas de veículos, viagens, documentos, manutenções e abastecimentos
são preservados. Não há exclusão física nem vínculo permanente com motorista.
A escolha de condutor continua sendo feita por operação.

Consulta exige `VEHICLES_READ`, com a restrição existente do perfil `MOTORISTA`;
criação, edição e desativação exigem `VEHICLES_WRITE`. A consulta de veículos
atribuídos ao próprio motorista e o início do fluxo legado `/trips` continuam
dependendo dos provedores operacionais `VehicleAssignmentQuery` e
`TripVehicleAuthorization`; a ausência desses provedores retorna o erro explícito
existente, sem atribuições fictícias. O cadastro não altera esse contrato.

## Verificação local

Com Java 21, PostgreSQL 18 e dependências do front-end disponíveis:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-vehicles-local.ps1
```

O runner utiliza um cluster PostgreSQL local isolado, aplica Flyway, executa a
suíte Maven e valida o cadastro no navegador contra a API real. Não lê
`.env.integration.local` nem utiliza o banco remoto. Os testes de integração
permanecem compatíveis com Testcontainers quando executados sem o runner.

Na verificação inicial da base antiga, a suíte Maven executou **228 testes**, sem falhas,
erros ou testes ignorados. Os oito cenários de integração de cadastro verificam
também duplicidade concorrente e igualdade dos históricos antes/depois da edição
e desativação. Os dois cenários no navegador passaram contra a API real: cadastro,
recarga, edição, duplicidade, listagem/disponibilidade e consulta/desativação após
reiniciar o processo Java com o mesmo banco. As capturas em 1440 px e 390 px foram
inspecionadas visualmente. O cluster local e os processos da verificação foram
encerrados; as evidências ficam em `target/vehicle-verification/`.

Na mesma rodada inicial do front-end, passaram os **344 testes em 47 arquivos**, além da
verificação focada após sincronizar os tipos OpenAPI. TypeScript, build de
produção e ESLint também passaram. As alterações de cadastro de motoristas que
já estavam no checkout foram preservadas.

A validação atual na base operacional, posterior à integração das permissões
auditadas de motoristas, está em
[Publicação dos cadastros](publicacao-cadastros-20261203.md).
As contagens históricas acima não representam a suíte final desta publicação.
