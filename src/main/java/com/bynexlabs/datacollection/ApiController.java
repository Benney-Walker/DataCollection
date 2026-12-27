package com.bynexlabs.datacollection;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {
    public record Assembly(Long id, String name) {}
    public record NewAssembly(String name) {}
    /** The browser picks the id, so retrying after a dropped connection can't save the same member twice. */
    public record Submission(UUID id, Long assemblyId, Map<String, String> data) {}
    public record Entry(Instant createdAt, Map<String, String> data) {}

    private static final String INSERT = "insert into members (id, assembly_id, "
            + Arrays.stream(MemberField.values()).map(f -> f.column).collect(Collectors.joining(", "))
            + ") values (:id, :assemblyId, "
            + Arrays.stream(MemberField.values()).map(f -> f.isDate() ? "cast(:" + f.json + " as date)" : ":" + f.json)
                    .collect(Collectors.joining(", "))
            + ") on conflict (id) do nothing";

    private final JdbcClient db;

    ApiController(JdbcClient db) {
        this.db = db;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @GetMapping("/assemblies")
    List<Assembly> assemblies() {
        return db.sql("select id, name from assemblies order by lower(name)").query(Assembly.class).list();
    }

    @PostMapping("/assemblies")
    ResponseEntity<?> addAssembly(@RequestBody NewAssembly body) {
        return saveAssembly(body.name(), HttpStatus.CREATED, "insert into assemblies(name) values (:name) returning id, name", Map.of());
    }

    @PutMapping("/assemblies/{id}")
    ResponseEntity<?> renameAssembly(@PathVariable long id, @RequestBody NewAssembly body) {
        return saveAssembly(body.name(), HttpStatus.OK, "update assemblies set name = :name where id = :id returning id, name", Map.of("id", id));
    }

    private ResponseEntity<?> saveAssembly(String typed, HttpStatus success, String sql, Map<String, ?> params) {
        String name = clean(typed);
        if (name == null || name.length() > 200) return error(HttpStatus.BAD_REQUEST, "Enter a name of up to 200 characters.");
        try {
            Optional<Assembly> saved = db.sql(sql).params(params).param("name", name).query(Assembly.class).optional();
            if (saved.isEmpty()) return error(HttpStatus.NOT_FOUND, "That assembly is no longer on the list.");
            return ResponseEntity.status(success).body(saved.get());
        } catch (DuplicateKeyException e) {
            return error(HttpStatus.CONFLICT, "\"" + name + "\" is already on the list.");
        }
    }

    @GetMapping("/assemblies/{id}/submissions")
    List<Entry> submissions(@PathVariable long id) {
        return db.sql("select * from members where assembly_id = :id order by created_at, id").param("id", id)
                .query((rs, n) -> {
                    Map<String, String> data = new LinkedHashMap<>();
                    for (MemberField f : MemberField.values()) {
                        String value = rs.getString(f.column);
                        if (value != null) data.put(f.json, value);
                    }
                    return new Entry(rs.getTimestamp("created_at").toInstant(), data);
                }).list();
    }

    @PostMapping("/submissions")
    ResponseEntity<?> submit(@RequestBody Submission body) {
        if (body.id() == null || body.assemblyId() == null || body.data() == null) {
            return error(HttpStatus.BAD_REQUEST, "Choose an assembly and fill in the form first.");
        }
        Map<String, Object> params = new HashMap<>();
        params.put("id", body.id());
        params.put("assemblyId", body.assemblyId());
        for (MemberField f : MemberField.values()) {
            String value = clean(body.data().get(f.json));
            if (value == null && f.requiredLabel != null) return error(HttpStatus.BAD_REQUEST, f.requiredLabel + " is required.");
            if (value != null && f.isDate()) {
                try {
                    LocalDate.parse(value);
                } catch (DateTimeParseException e) {
                    return error(HttpStatus.BAD_REQUEST, "\"" + value + "\" is not a valid date.");
                }
            }
            params.put(f.json, value != null && f.isFreeText() ? allCaps(value) : value);
        }
        try {
            db.sql(INSERT).params(params).update();
        } catch (DataIntegrityViolationException e) {
            return error(HttpStatus.BAD_REQUEST, "That assembly is no longer on the list. Choose another one.");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", body.id()));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.replace("\0", "").strip();
    }

    private static String allCaps(String text) {
        return text.replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private static ResponseEntity<?> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
