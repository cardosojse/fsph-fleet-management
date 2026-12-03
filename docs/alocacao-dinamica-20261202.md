# Alocação dinâmica e autorização de abastecimentos — 02/12/2026

Adaptação pontual sobre `c28a6931d973c8dec824811dd974c304cae50654`, preparada para revisão no repositório unificado. Não foi publicada nem aplicada ao servidor atual.

`VehicleService` e `TripService` já dependiam dos contratos `VehicleAssignmentQuery` e `TripVehicleAuthorization`, mas não havia implementação de produção. Isso impedia a consulta `/api/v1/vehicles/me` e o início/conclusão de viagens pelo motorista. Além disso, `FuelingService` aceitava qualquer veículo ativo informado por um motorista com `FUELINGS_WRITE`, mesmo fora dos veículos apresentados pela interface.

`DynamicVehicleAssignments` implementa os dois contratos com as alocações operacionais existentes:

- Rotas `PLANNED` ou `IN_PROGRESS` e viagens `OPEN` concedem acesso ao veículo associado ao motorista.
- Veículo, motorista e usuário devem estar ativos; o usuário vinculado deve continuar com perfil `MOTORISTA`.
- Rotas canceladas/concluídas e viagens concluídas deixam de conceder acesso. A consulta considera o estado persistido, sem cache de vínculo permanente.
- A mesma combinação originada por rota e viagem aparece uma vez. O setor do motorista pode diferir do setor do veículo.

Uma rota planejada autoriza a preparação do veículo antes do início, sem criar um vínculo exclusivo por setor ou impedir outra alocação após seu encerramento/cancelamento. As regras existentes de conflitos de horários e de viagens abertas continuam sendo aplicadas pelos serviços responsáveis. A mudança não cria tabelas nem altera migrations.

No registro de abastecimento, a API verifica novamente o vínculo do motorista depois de bloquear o veículo. Um veículo fora da alocação produz `403 ACCESS_DENIED` antes da gravação e do avanço do hodômetro. Os demais perfis continuam sujeitos à autoridade `FUELINGS_WRITE` do controller, preservando o registro administrativo da frota.

`DynamicVehicleAssignmentsIntegrationTests` cobre consultas reais em PostgreSQL isolado, ausência do antigo erro de provider, alocações planejadas/em andamento/abertas, rejeição de veículo não atribuído, cancelamento/conclusão, troca de motorista entre setores, recursos inativos, mudança de perfil, deduplicação e registro administrativo. Os testes anteriores de consumo passaram a declarar explicitamente a autorização e a rota usadas por seus motoristas; o cenário de persistência de viagens mantém seu provider de teste como `@Primary`.

O patch deve ser aplicado após o patch de importação da mesma integração. Os resultados da execução técnica atual são registrados no relatório geral da integração. A informação antiga de indisponibilidade em `docs/lotacao-usuarios.md` descreve o estado anterior a esta adaptação.
