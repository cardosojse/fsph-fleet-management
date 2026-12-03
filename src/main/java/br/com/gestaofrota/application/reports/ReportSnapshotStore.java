package br.com.gestaofrota.application.reports;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;

/** Shared by application instances; persisted snapshots survive process restarts. */
@Service
public class ReportSnapshotStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    public ReportSnapshotStore(JdbcTemplate jdbc, ObjectMapper mapper) { this.jdbc=jdbc; this.mapper=mapper; }

    @Transactional
    public void put(String namespace, UUID id, Object value) {
        jdbc.update("DELETE FROM report_snapshots WHERE expires_at <= now()");
        jdbc.update("INSERT INTO report_snapshots(id, namespace, payload, expires_at) VALUES (?, ?, ?, now() + interval '30 minutes')",
                id, namespace, mapper.writeValueAsString(value));
    }
    @Transactional(readOnly=true)
    public <T> T get(String namespace, UUID id, Class<T> type) {
        var rows=jdbc.query("SELECT payload FROM report_snapshots WHERE id=? AND namespace=? AND expires_at>now()",
                (rs, row) -> mapper.readValue(rs.getString(1), type), id, namespace);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
