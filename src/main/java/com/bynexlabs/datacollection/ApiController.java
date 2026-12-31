package com.bynexlabs.datacollection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {
    public record Assembly(Long id, String name) {}
    public record NewAssembly(String name) {}
    /** The browser picks the id, so retrying after a dropped connection can't save the same member twice. */
    public record Submission(UUID id, Long assemblyId, Map<String, String> data) {}
    public record Update(Integer version, Map<String, String> data) {}
    public record Move(Long from, Long to) {}
    public record ImportRow(UUID id, Map<String, String> data) {}
    public record Import(List<ImportRow> rows) {}
    public record RowError(int index, String error) {}

    private static final int IMPORT_LIMIT = 1000;

    private final JdbcClient db;
    private final MemberRepository members;

    ApiController(JdbcClient db, MemberRepository members) {
        this.db = db;
        this.members = members;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "ok");
    }

    /** Only reached with the right login, so the login page uses it to check one. */
    @GetMapping("/login")
    Map<String, String> login() {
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
        String name = MemberRepository.clean(typed);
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
    List<MemberRepository.Entry> submissions(@PathVariable long id) {
        return members.inAssembly(id);
    }

    @GetMapping("/assemblies/{id}/members")
    List<MemberRepository.Match> search(@PathVariable long id, @RequestParam(defaultValue = "") String search) {
        return members.search(id, search);
    }

    @PostMapping("/submissions")
    ResponseEntity<?> submit(@RequestBody Submission body) {
        if (body.id() == null || body.assemblyId() == null) {
            return error(HttpStatus.BAD_REQUEST, "Choose an assembly and fill in the form first.");
        }
        try {
            members.add(body.id(), body.assemblyId(), MemberRepository.tidy(body.data()));
        } catch (DataIntegrityViolationException e) {
            return error(HttpStatus.BAD_REQUEST, "That assembly is no longer on the list. Choose another one.");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", body.id()));
    }

    @GetMapping("/submissions/{id}")
    ResponseEntity<?> member(@PathVariable UUID id) {
        Optional<MemberRepository.Member> member = members.find(id);
        return member.isPresent() ? ResponseEntity.ok(member.get()) : gone();
    }

    @PutMapping("/submissions/{id}")
    ResponseEntity<?> update(@PathVariable UUID id, @RequestBody Update body) {
        if (body.version() == null) return error(HttpStatus.BAD_REQUEST, "Open the member again before saving.");
        Map<String, String> data = MemberRepository.tidy(body.data());
        Optional<Integer> saved = members.update(id, body.version(), data);
        if (saved.isPresent()) return ResponseEntity.ok(Map.of("id", id, "version", saved.get()));

        Optional<MemberRepository.Member> current = members.find(id);
        if (current.isEmpty()) return gone();
        // The first try was saved but its answer got lost, so the retry has nothing left to change.
        if (current.get().data().equals(data)) return ResponseEntity.ok(Map.of("id", id, "version", current.get().version()));
        return error(HttpStatus.CONFLICT, "Someone else changed this member after you opened it. Open the member again to see the latest details.");
    }

    @PutMapping("/submissions/{id}/assembly")
    ResponseEntity<?> move(@PathVariable UUID id, @RequestBody Move body) {
        if (body.from() == null || body.to() == null) return error(HttpStatus.BAD_REQUEST, "Choose an assembly to move the member to.");
        try {
            members.move(id, body.from(), body.to());
        } catch (DataIntegrityViolationException e) {
            return error(HttpStatus.NOT_FOUND, "That assembly is no longer on the list.");
        }
        Optional<MemberRepository.Member> member = members.find(id);
        if (member.isEmpty()) return gone();
        // Already being there is a success too, because the answer to the first try may have got lost.
        if (member.get().assemblyId() != body.to()) {
            return error(HttpStatus.CONFLICT, "Someone else already moved this member to another assembly.");
        }
        return ResponseEntity.ok(Map.of("id", id, "assemblyId", body.to(), "duplicate", members.hasDuplicate(member.get())));
    }

    /** Saves every row or none. Ids that are already saved are skipped, so a sheet can be sent again safely. */
    @Transactional
    @PostMapping("/assemblies/{id}/import")
    public ResponseEntity<?> importMembers(@PathVariable long id, @RequestBody Import body) {
        List<ImportRow> rows = body.rows();
        if (rows == null || rows.isEmpty()) return error(HttpStatus.BAD_REQUEST, "There are no members to import.");
        if (rows.size() > IMPORT_LIMIT) return error(HttpStatus.BAD_REQUEST, "Send at most " + IMPORT_LIMIT + " members at a time.");
        if (db.sql("select id from assemblies where id = :id").param("id", id).query(Long.class).optional().isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "That assembly is no longer on the list.");
        }

        List<RowError> errors = new ArrayList<>();
        Map<UUID, Map<String, String>> tidied = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportRow row = rows.get(i);
            try {
                if (row.id() == null) throw new InvalidMemberException("This row has no id.");
                tidied.putIfAbsent(row.id(), MemberRepository.tidy(row.data()));
            } catch (InvalidMemberException e) {
                errors.add(new RowError(i, e.getMessage()));
            }
        }
        if (!errors.isEmpty()) {
            RowError first = errors.get(0);
            String message = nameOf(rows.get(first.index()), first.index()) + ": " + first.error() + " Nothing was saved.";
            return ResponseEntity.badRequest().body(Map.of("error", message, "rows", errors));
        }
        return ResponseEntity.ok(Map.of("saved", members.addAll(id, tidied)));
    }

    @ExceptionHandler(InvalidMemberException.class)
    ResponseEntity<?> invalid(InvalidMemberException e) {
        return error(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    private static String nameOf(ImportRow row, int index) {
        Map<String, String> data = row.data() == null ? Map.of() : row.data();
        String name = Stream.of("firstName", "middleName", "lastName").map(f -> MemberRepository.clean(data.get(f)))
                .filter(Objects::nonNull).collect(Collectors.joining(" "));
        return name.isEmpty() ? "Row " + (index + 1) : name;
    }

    private static ResponseEntity<?> gone() {
        return error(HttpStatus.NOT_FOUND, "That member is no longer saved.");
    }

    private static ResponseEntity<?> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
