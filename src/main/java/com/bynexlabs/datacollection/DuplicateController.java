package com.bynexlabs.datacollection;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Duplicates are always saved. This lists them for the admin, who keeps one or all of them. */
@RestController
@RequestMapping("/api/duplicates")
public class DuplicateController {
    public record Ref(UUID id, Integer version) {}
    public record Choice(List<Ref> keep, List<Ref> remove) {}
    public record Candidate(UUID id, int version, Instant createdAt, Map<String, String> data) {}
    /** Kept means the admin has already decided about every matching pair in the group. */
    public record Group(long assemblyId, boolean kept, List<Candidate> members) {}
    private record Row(long assemblyId, Candidate member, PersonName name) {}

    private final JdbcClient db;

    DuplicateController(JdbcClient db) {
        this.db = db;
    }

    /** Groups still to decide on, or with all=true also those already kept, so a mistake can be corrected. */
    @GetMapping
    List<Group> duplicates(@RequestParam(defaultValue = "false") boolean all) {
        Set<Set<UUID>> separate = new HashSet<>(db.sql("select member_a, member_b from separate_people")
                .query((rs, n) -> Set.of(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list());
        return groups().stream()
                .map(g -> new Group(g.get(0).assemblyId(), !hasOpenPair(g, separate), g.stream().map(Row::member).toList()))
                .filter(g -> all || !g.kept()).toList();
    }

    @Transactional
    @PostMapping("/resolve")
    public ResponseEntity<?> resolve(@RequestBody Choice choice) {
        List<Ref> keep = choice.keep() == null ? List.of() : choice.keep();
        List<Ref> remove = choice.remove() == null ? List.of() : choice.remove();
        Map<UUID, Integer> wanted = new HashMap<>();
        for (List<Ref> refs : List.of(keep, remove)) {
            for (Ref r : refs) {
                if (r == null || r.id() == null || r.version() == null || wanted.put(r.id(), r.version()) != null) {
                    return error(HttpStatus.BAD_REQUEST, "Each member must be listed once, with its version.");
                }
            }
        }
        if (keep.isEmpty()) return error(HttpStatus.BAD_REQUEST, "Choose at least one member to keep.");

        // Locked in a fixed order, so two admins choosing at once take turns instead of blocking each other.
        Map<UUID, Integer> current = new HashMap<>();
        Set<Long> assemblies = new HashSet<>();
        db.sql("select id, version, assembly_id from members where id in (:ids) order by id for update").param("ids", wanted.keySet())
                .query(rs -> {
                    current.put(rs.getObject("id", UUID.class), rs.getInt("version"));
                    assemblies.add(rs.getLong("assembly_id"));
                });
        boolean keptAreCurrent = keep.stream().allMatch(r -> r.version().equals(current.get(r.id())));
        // The first try worked but its answer got lost, so there is nothing left to do.
        if (keptAreCurrent && !remove.isEmpty() && remove.stream().noneMatch(r -> current.containsKey(r.id()))) {
            return ResponseEntity.ok(Map.of("removed", remove.size()));
        }
        // Moving a member keeps its version, so a move shows up as more than one assembly.
        if (!current.equals(wanted) || assemblies.size() > 1) {
            return error(HttpStatus.CONFLICT, "Someone changed, moved or removed one of these members. Check the latest details and choose again.");
        }
        if (groups().stream().noneMatch(g -> ids(g).containsAll(wanted.keySet()))) {
            return error(HttpStatus.BAD_REQUEST, "These members are not duplicates of each other.");
        }

        List<UUID> kept = keep.stream().map(Ref::id).toList();
        if (kept.size() > 1) {
            db.sql("insert into separate_people select a.id, b.id from members a join members b on a.id < b.id "
                    + "where a.id in (:ids) and b.id in (:ids) on conflict do nothing").param("ids", kept).update();
        }
        if (!remove.isEmpty()) {
            List<UUID> removed = remove.stream().map(Ref::id).toList();
            db.sql("insert into removed_members (id, record) select id, to_jsonb(m) from members m where id in (:ids)").param("ids", removed).update();
            db.sql("delete from members where id in (:ids)").param("ids", removed).update();
        }
        return ResponseEntity.ok(Map.of("removed", remove.size()));
    }

    /** Everyone linked by matching names, within one assembly and birth date. Oldest first. */
    private List<List<Row>> groups() {
        List<Row> rows = db.sql("select * from (select *, count(*) over (partition by assembly_id, date_of_birth) as same "
                        + "from members) m where same > 1 order by assembly_id, created_at, id")
                .query((rs, n) -> {
                    Map<String, String> data = MemberRepository.data(rs);
                    Candidate member = new Candidate(rs.getObject("id", UUID.class), rs.getInt("version"),
                            rs.getTimestamp("created_at").toInstant(), data);
                    return new Row(rs.getLong("assembly_id"), member, PersonName.of(data));
                }).list();
        Map<List<Object>, List<Row>> sameBirthday = new LinkedHashMap<>();
        for (Row r : rows) {
            sameBirthday.computeIfAbsent(List.of(r.assemblyId(), r.member().data().get("dateOfBirth")), k -> new ArrayList<>()).add(r);
        }
        List<List<Row>> groups = new ArrayList<>();
        sameBirthday.values().forEach(bucket -> groups.addAll(linked(bucket)));
        return groups;
    }

    private static List<List<Row>> linked(List<Row> bucket) {
        List<List<Row>> groups = new ArrayList<>();
        List<Row> left = new ArrayList<>(bucket);
        while (!left.isEmpty()) {
            Set<Row> group = new HashSet<>();
            Deque<Row> toCheck = new ArrayDeque<>(List.of(left.remove(0)));
            while (!toCheck.isEmpty()) {
                Row r = toCheck.pop();
                group.add(r);
                left.removeIf(other -> {
                    boolean match = r.name().matches(other.name());
                    if (match) toCheck.push(other);
                    return match;
                });
            }
            if (group.size() > 1) groups.add(bucket.stream().filter(group::contains).toList());
        }
        return groups;
    }

    private static boolean hasOpenPair(List<Row> group, Set<Set<UUID>> separate) {
        for (int i = 0; i < group.size(); i++) {
            for (int j = i + 1; j < group.size(); j++) {
                Row a = group.get(i);
                Row b = group.get(j);
                if (a.name().matches(b.name()) && !separate.contains(Set.of(a.member().id(), b.member().id()))) return true;
            }
        }
        return false;
    }

    private static Collection<UUID> ids(List<Row> group) {
        return group.stream().map(r -> r.member().id()).toList();
    }

    private static ResponseEntity<?> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
