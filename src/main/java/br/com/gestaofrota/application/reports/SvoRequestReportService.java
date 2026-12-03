package br.com.gestaofrota.application.reports;

import br.com.gestaofrota.infra.repositories.SvoDeathRequestRepository;
import br.com.gestaofrota.domain.enums.SvoRequestStatus;
import br.com.gestaofrota.domain.reports.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class SvoRequestReportService {
    private final SvoDeathRequestRepository requests;
    public SvoRequestReportService(SvoDeathRequestRepository requests) { this.requests=requests; }
    public ReportData triage(Instant reference) {
        var rows=new ArrayList<List<String>>();
        for (var status:SvoRequestStatus.values()) rows.add(List.of(switch(status) {
            case PENDING_TRIAGE -> "Triagens pendentes";
            case TRIAGED -> "Solicitações aprovadas";
            case REJECTED -> "Solicitações recusadas";
            case CANCELED -> "Solicitações canceladas";
            case ORDER_GENERATED -> "Ordens geradas";
        }, Long.toString(requests.countByStatus(status))));
        return new ReportData("Triagem do SVO", "Solicitações de óbito do SVO", List.of("Indicador", "Quantidade"), rows,
                new ReportHeader(ReportHeader.Module.SVO, ReportHeader.Kind.INDIVIDUAL, reference), Map.of(1, ReportData.NumberFormat.INTEGER));
    }
    public ReportData daily(Instant reference) {
        var rows=new ArrayList<List<String>>();
        var zone=ZoneId.of("America/Sao_Paulo");
        var today=reference.atZone(zone).toLocalDate();
        for(int i=6;i>=0;i--) {
            var day=today.minusDays(i);
            rows.add(List.of(day.format(DateTimeFormatter.ofPattern("dd/MM/uuuu")), Long.toString(
                    requests.countCreatedInPeriod(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()))));
        }
        return new ReportData("Solicitações do SVO por dia", "Últimos 7 dias · solicitações de óbito", List.of("Data", "Solicitações"), rows,
                new ReportHeader(ReportHeader.Module.SVO, ReportHeader.Kind.INDIVIDUAL, reference), Map.of(1, ReportData.NumberFormat.INTEGER));
    }
    public SvoGeneralReportService.Result general() {
        var reference=Instant.now();
        var header=new ReportHeader(ReportHeader.Module.SVO, ReportHeader.Kind.GENERAL, reference);
        return new SvoGeneralReportService.Result(header, List.of(section("triage",triage(reference),header), section("daily-requests",daily(reference),header)));
    }
    private SvoGeneralReportService.Section section(String key, ReportData data, ReportHeader header) {
        return new SvoGeneralReportService.Section(key, new ReportData(data.title(),data.source(),data.columns(),data.rows(),header,data.numericColumns()));
    }
}
