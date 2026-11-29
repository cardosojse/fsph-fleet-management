# Importação da carga inicial da frota

## Diagnóstico da base atual

- Veículos: `Vehicle`, `VehicleService`, `VehicleController`, `VehicleRepository` e migration V6. O cadastro exige placa única, modelo, capacidade total de assentos, tipo de uso e hodômetro; setor é opcional.
- Motoristas: `Driver`, `DriverService`, `DriverController`, `DriverRepository` e migration V8. Cada motorista referencia um `User` ativo de perfil `MOTORISTA`, com setor e e-mail únicos. A CNH é cadastrada separadamente e é exigida para agendar viagens.
- Fornecedores: existe apenas `PrimeFuelStation`, que representa postos credenciados para abastecimento. Não representa locadoras.
- Contratos e vínculo de locação: não existem no modelo atual. A associação entre veículo e motorista é feita no agendamento de viagem; não há designação cadastral permanente.
- Não há endpoint de importação, planilha modelo, prévia nem relatório de inconsistências.

## O que o Anexo A informa

O Anexo A do DVP de setembro de 2026 é preliminar. Contém nove veículos com placa, nome de motorista e vagas disponíveis: sete no contrato descrito como L&L / locadora Cronos Drive, um da Reis Transportes e um Fiat Ducato próprio. Contém ainda três Chevrolet S10 próprias do SVO sem placa, cada uma com capacidade declarada para quatro óbitos. Não informa CNPJ, identificador formal de contrato, e-mail/usuário/CNH dos motoristas, hodômetro, modelo de oito dos nove veículos com placa, nem a capacidade de assentos das S10.

## Pendências de negócio que impedem a carga do Anexo A como está

1. Confirmar razão social e CNPJ da locadora responsável por cada contrato; esclarecer a relação entre L&L e Cronos Drive.
2. Confirmar identificador de cada contrato e se o veículo pode mudar de contrato ao longo do tempo. O usuário confirmou que os motoristas listados representam apenas a situação atual, não uma vinculação permanente.
3. O usuário confirmou que “vagas disponíveis” exclui o motorista. Para a frota administrativa, `Vehicle.capacity` deve receber vagas + 1. Capacidade de óbitos precisa de campo próprio e não equivale a assentos.
4. Informar placa, modelo, hodômetro e capacidade de assentos de todos os veículos a cadastrar.
5. Informar e-mail, setor, situação do usuário e CNH dos motoristas, ou indicar usuários já cadastrados. Definir como fornecer credenciais iniciais sem colocar senhas na planilha.
6. Confirmar se a carga deve criar apenas registros novos ou atualizar existentes. Até essa definição, duplicatas devem ser erros impeditivos.

## Regras de segurança para a implementação

- A validação deve ser somente leitura para dados de negócio.
- A confirmação deve usar o mesmo conteúdo de arquivo validado, conferir novamente o banco e gravar tudo em uma transação.
- Placa, e-mail e CNPJ devem ser normalizados antes de verificar duplicidade dentro da planilha e no banco.
- Nenhum valor ausente no Anexo A deve ser fabricado na planilha modelo.

## Primeira etapa implementada

O endpoint `/api/v1/fleet-imports/template` disponibiliza modelo Excel com as quatro abas obrigatórias e instruções. Veículos usam os mesmos campos obrigatórios do cadastro individual, com setor identificado por nome. A aba Motoristas informa o e-mail de um usuário `MOTORISTA` já existente; não inclui senha nem cria usuários. Os nomes do Anexo A servem apenas para conferência, sem vínculo permanente com veículo.

`POST /validate` recebe o arquivo, verifica estrutura, campos, duplicidades e cadastros existentes, e retorna prévia, erros, avisos e um token assinado vinculado ao hash SHA-256 do arquivo e ao administrador. A operação é somente leitura. `POST /report` devolve os problemas em Excel. `POST /confirm` exige o mesmo arquivo e token válido, revalida os dados e grava veículos, motoristas e o registro da carga na mesma transação. O hash único de `fleet_import_runs` impede repetir o mesmo arquivo. `GET /api/v1/fleet-imports` lista as cargas concluídas.

As abas Fornecedores e Vínculos fazem parte do modelo e da validação estrutural, mas qualquer linha preenchida nelas gera erro impeditivo. O usuário informou que ainda não há CNPJ das locadoras nem código oficial de contrato. Portanto, não foram criadas entidades de locadoras, contratos ou vínculos contratuais. Essa etapa continua pendente e impede considerar a importação integral concluída. Também não foram criados campos de capacidade de óbitos das S10 sem definição de como essa capacidade será usada nos fluxos operacionais.
