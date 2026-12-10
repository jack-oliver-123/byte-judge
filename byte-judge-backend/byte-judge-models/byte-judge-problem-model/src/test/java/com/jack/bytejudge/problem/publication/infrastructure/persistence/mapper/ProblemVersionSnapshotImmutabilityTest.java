package com.jack.bytejudge.problem.publication.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The published version is immutable: a snapshot may be inserted once and read, never rewritten.
 *
 * <p>V9 deliberately carries no triggers, because MySQL triggers cannot tell an application write
 * from a migration or an operator fix, and a trigger that silently reverts a write is worse than a
 * failing test. The guarantee therefore lives in one place: the mapper exposes no statement that
 * updates or deletes snapshot rows. This test reads the statements themselves, so adding an
 * {@code @Update} or {@code @Delete} against a snapshot table fails here instead of surfacing as a
 * published version whose content quietly changed after the fact.
 */
class ProblemVersionSnapshotImmutabilityTest {

    private static final List<String> SNAPSHOT_TABLES = List.of(
            "problem_version_snapshot",
            "problem_version_artifact",
            "problem_version_program");

    @Test
    void noStatementRewritesASnapshotRow() {
        List<String> offences = new ArrayList<>();
        for (Method method : ProblemVersionMapper.class.getDeclaredMethods()) {
            collectOffence(method, method.getAnnotation(Update.class), "UPDATE", offences);
            collectOffence(method, method.getAnnotation(Delete.class), "DELETE", offences);
        }
        assertThat(offences)
                .as("snapshot tables must be write-once; found mutating statements")
                .isEmpty();
    }

    @Test
    void snapshotInsertsTargetOnlySnapshotTables() {
        List<String> inserts = new ArrayList<>();
        for (Method method : ProblemVersionMapper.class.getDeclaredMethods()) {
            Insert insert = method.getAnnotation(Insert.class);
            if (insert == null) {
                continue;
            }
            String sql = combine(insert.value());
            String lower = sql.toLowerCase(Locale.ROOT);
            if (SNAPSHOT_TABLES.stream().anyMatch(lower::contains)) {
                inserts.add(method.getName());
            }
        }
        // One insert per snapshot table; a version publishes exactly one snapshot.
        assertThat(inserts).hasSize(3);
    }

    private static void collectOffence(Method method, Object annotation, String kind,
                                       List<String> offences) {
        if (annotation == null) {
            return;
        }
        String sql = annotation instanceof Update update ? combine(update.value())
                : combine(((Delete) annotation).value());
        String lower = sql.toLowerCase(Locale.ROOT);
        if (SNAPSHOT_TABLES.stream().anyMatch(lower::contains)) {
            offences.add(kind + " " + method.getName());
        }
    }

    private static String combine(String[] statements) {
        return String.join("\n", statements);
    }
}