package br.com.gestaofrota.application.reports;

import br.com.gestaofrota.domain.reports.*;
import org.springframework.web.context.request.*;

public final class ReportRequestContext {
    private ReportRequestContext() {}
    public static String namespace(String category) {
        var attrs=RequestContextHolder.getRequestAttributes();
        return category + (attrs instanceof ServletRequestAttributes servlet
                && servlet.getRequest().getRequestURI().contains("/reports/fleet/") ? ":fleet" : ":svo");
    }
    public static ReportData apply(ReportData data) {
        var attrs=RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servlet && servlet.getRequest().getRequestURI().contains("/reports/fleet/")) {
            return new ReportData(data.title(), data.source(), data.columns(), data.rows(),
                    new ReportHeader(ReportHeader.Module.FLEET, data.header().kind(), data.header().referenceAt()), data.numericColumns());
        }
        return data;
    }
}
