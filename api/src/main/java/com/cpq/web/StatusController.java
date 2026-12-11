package com.cpq.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class StatusController {

    public record StatusResponse(
            String service,
            String version,
            String status,
            boolean database,
            int schemaTables,
            String javaVersion
    ) {}

    private final JdbcTemplate jdbcTemplate;
    private final String version;

    public StatusController(JdbcTemplate jdbcTemplate, @Value("${cpq.version:0.1.0}") String version) {
        this.jdbcTemplate = jdbcTemplate;
        this.version = version;
    }

    @GetMapping("/status")
    public StatusResponse status() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'",
                Integer.class
        );
        int tables = count != null ? count : 0;
        return new StatusResponse(
                "cpq-pricing-engine",
                version,
                "ok",
                true,
                tables,
                Runtime.version().toString()
        );
    }
}
