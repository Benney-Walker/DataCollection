package com.bynexlabs.datacollection;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSourceUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MemberRepository {
    record Entry(UUID id, Instant createdAt, Map<String, String> data) {}
    record Member(UUID id, long assemblyId, int version, Map<String, String> data) {}
    /** Only what is needed to tell people apart, because anyone with the link can search. */
    record Match(UUID id, String title, String firstName, String middleName, String lastName, String gender, int birthYear) {}

    private static final String INSERT = "insert into members (id, assembly_id, " + fields(f -> f.column)
            + ") values (:id, :assemblyId, " + fields(MemberRepository::placeholder) + ") on conflict (id) do nothing";
    private static final String UPDATE = "update members set " + fields(f -> f.column + " = " + placeholder(f))
            + ", version = version + 1 where id = :id and version = :version returning version";

    private final JdbcClient db;
    private final NamedParameterJdbcTemplate batch;

    MemberRepository(JdbcClient db, NamedParameterJdbcTemplate batch) {
        this.db = db;
        this.batch = batch;
    }

    /** Checks and tidies typed answers, leaving out empty ones. */
    static Map<String, String> tidy(Map<String, String> typed) {
        if (typed == null) throw new InvalidMemberException("Fill in the form first.");
        Map<String, String> data = new LinkedHashMap<>();
        for (MemberField f : MemberField.values()) {
            String value = clean(typed.get(f.json));
            if (value == null) {
                if (f.requiredLabel != null) throw new InvalidMemberException(f.requiredLabel + " is required.");
                continue;
            }
            if (f.isDate()) {
                try {
                    LocalDate.parse(value);
                } catch (DateTimeParseException e) {
                    throw new InvalidMemberException("\"" + value + "\" is not a valid date.");
                }
            }
            data.put(f.json, f.isFreeText() ? value.replaceAll("\\s+", " ").toUpperCase(Locale.ROOT) : value);
        }
        return data;
    }

    static String clean(String value) {
        if (value == null) return null;
        String text = value.replace("\0", "").strip();
        return text.isEmpty() ? null : text;
    }

    void add(UUID id, long assemblyId, Map<String, String> data) {
        db.sql(INSERT).params(params(id, assemblyId, data)).update();
    }

    /** The number of members added, not counting ids that were already saved. */
    int addAll(long assemblyId, Map<UUID, Map<String, String>> members) {
        List<Map<String, Object>> rows = new ArrayList<>();
        members.forEach((id, data) -> rows.add(params(id, assemblyId, data)));
        return Arrays.stream(batch.batchUpdate(INSERT, SqlParameterSourceUtils.createBatch(rows))).sum();
    }

    /** The new version, or empty when the member is gone or no longer at the given version. */
    Optional<Integer> update(UUID id, int version, Map<String, String> data) {
        Map<String, Object> params = params(id, null, data);
        params.put("version", version);
        return db.sql(UPDATE).params(params).query(Integer.class).optional();
    }

    /** Does nothing when the member is not in the assembly it should move from. The version stays, so an edit in progress can still be saved. */
    void move(UUID id, long from, long to) {
        db.sql("update members set assembly_id = :to where id = :id and assembly_id = :from")
                .param("id", id).param("from", from).param("to", to).update();
    }

    /** Whether someone else in the member's assembly has the same birth date and a matching name. */
    boolean hasDuplicate(Member member) {
        PersonName name = PersonName.of(member.data());
        return db.sql("select o.* from members o join members m on m.assembly_id = o.assembly_id and m.date_of_birth = o.date_of_birth "
                        + "where m.id = :id and o.id <> m.id").param("id", member.id())
                .query((rs, n) -> PersonName.of(data(rs))).list().stream().anyMatch(name::matches);
    }

    Optional<Member> find(UUID id) {
        return db.sql("select * from members where id = :id").param("id", id)
                .query((rs, n) -> new Member(id, rs.getLong("assembly_id"), rs.getInt("version"), data(rs))).optional();
    }

    List<Entry> inAssembly(long assemblyId) {
        return db.sql("select * from members where assembly_id = :id order by created_at, id").param("id", assemblyId)
                .query((rs, n) -> new Entry(rs.getObject("id", UUID.class), rs.getTimestamp("created_at").toInstant(), data(rs))).list();
    }

    /** Every word must appear somewhere in the first, middle or last name. Names are stored in all caps. */
    List<Match> search(long assemblyId, String typed) {
        String text = typed.strip().toUpperCase(Locale.ROOT);
        if (text.codePoints().filter(Character::isLetter).count() < 2) return List.of();
        String[] words = text.split("\\s+");
        StringBuilder sql = new StringBuilder("select id, title, first_name, middle_name, last_name, gender, "
                + "extract(year from date_of_birth)::int as birth_year from members where assembly_id = :id");
        Map<String, Object> params = new HashMap<>(Map.of("id", assemblyId));
        for (int i = 0; i < Math.min(words.length, 10); i++) {
            sql.append(" and position(:w").append(i).append(" in upper(concat_ws(' ', first_name, middle_name, last_name))) > 0");
            params.put("w" + i, words[i]);
        }
        sql.append(" order by first_name, last_name, middle_name, date_of_birth, id limit 20");
        return db.sql(sql.toString()).params(params).query(Match.class).list();
    }

    private static Map<String, Object> params(UUID id, Long assemblyId, Map<String, String> data) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("assemblyId", assemblyId);
        for (MemberField f : MemberField.values()) params.put(f.json, data.get(f.json));
        return params;
    }

    static Map<String, String> data(ResultSet rs) throws SQLException {
        Map<String, String> data = new LinkedHashMap<>();
        for (MemberField f : MemberField.values()) {
            String value = rs.getString(f.column);
            if (value != null) data.put(f.json, value);
        }
        return data;
    }

    private static String fields(Function<MemberField, String> part) {
        return Arrays.stream(MemberField.values()).map(part).collect(Collectors.joining(", "));
    }

    private static String placeholder(MemberField f) {
        return f.isDate() ? "cast(:" + f.json + " as date)" : ":" + f.json;
    }
}
