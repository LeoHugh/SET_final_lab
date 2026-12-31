// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.dao;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.sconnect.common.util.JacksonUtil;
import com.sconnect.server.simulation.model.CoreSimulationContracts.BuiltInCase;
import com.sconnect.server.simulation.model.CoreSimulationContracts.EngineMetadata;
import com.sconnect.server.simulation.model.CoreSimulationContracts.GridModelResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelFormat;
import com.sconnect.server.simulation.model.CoreSimulationContracts.ModelSourceType;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorPayload;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskResponse;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatusView;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC access to {@code simulation_model}, {@code simulation_task} and {@code simulation_outbox}.
 * Column names mirror {@code upgrade/lts/4.4.2.0/schema_update.sql} verbatim.
 */
@ScCoreComponent
@Repository
public class SimulationRepository {

    private static final String MODEL_COLUMNS = "id, tenant_id, name, source_type, built_in_case, format, "
            + "object_key, sha256, size_bytes, bus_count, branch_count, generator_count, deleted, created_by, created_time";

    private static final String TASK_COLUMNS = "t.id, t.tenant_id, t.model_id, t.model_sha256, t.name, t.task_type, "
            + "t.status, t.progress_percent, t.parameters_json, t.summary_json, t.result_object_key, t.result_sha256, "
            + "t.diagram_sld_key, t.diagram_nad_key, t.error_code, t.error_reason, t.error_message, t.error_retryable, "
            + "t.engine_json, t.trace_id, t.created_by, t.created_time, t.started_time, t.finished_time, t.duration_ms, "
            + "t.updated_time, m.source_type AS model_source_type, m.format AS model_format";

    private static final String TASK_FROM = " FROM simulation_task t LEFT JOIN simulation_model m ON m.id = t.model_id ";

    private static final RowMapper<ModelRow> MODEL_MAPPER = (rs, index) -> new ModelRow(
            uuid(rs, "id"),
            uuid(rs, "tenant_id"),
            rs.getString("name"),
            enumOrNull(ModelSourceType.class, rs.getString("source_type")),
            enumOrNull(BuiltInCase.class, rs.getString("built_in_case")),
            enumOrNull(ModelFormat.class, rs.getString("format")),
            rs.getString("object_key"),
            rs.getString("sha256"),
            rs.getLong("size_bytes"),
            rs.getInt("bus_count"),
            rs.getInt("branch_count"),
            rs.getInt("generator_count"),
            rs.getBoolean("deleted"),
            uuid(rs, "created_by"),
            rs.getLong("created_time"));

    private static final RowMapper<TaskRow> TASK_MAPPER = (rs, index) -> new TaskRow(
            uuid(rs, "id"),
            uuid(rs, "tenant_id"),
            uuid(rs, "model_id"),
            rs.getString("model_sha256"),
            rs.getString("name"),
            enumOrNull(SimulationTaskType.class, rs.getString("task_type")),
            enumOrNull(SimulationTaskStatus.class, rs.getString("status")),
            rs.getInt("progress_percent"),
            rs.getString("parameters_json"),
            rs.getString("summary_json"),
            rs.getString("result_object_key"),
            rs.getString("result_sha256"),
            rs.getString("diagram_sld_key"),
            rs.getString("diagram_nad_key"),
            rs.getString("error_code"),
            rs.getString("error_reason"),
            rs.getString("error_message"),
            nullableBoolean(rs, "error_retryable"),
            rs.getString("engine_json"),
            rs.getString("trace_id"),
            uuid(rs, "created_by"),
            rs.getLong("created_time"),
            nullableLong(rs, "started_time"),
            nullableLong(rs, "finished_time"),
            nullableLong(rs, "duration_ms"),
            rs.getLong("updated_time"),
            enumOrNull(ModelSourceType.class, rs.getString("model_source_type")),
            enumOrNull(ModelFormat.class, rs.getString("model_format")));

    private final JdbcTemplate jdbcTemplate;

    public SimulationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // --- simulation_model ---

    public void insertModel(ModelRow model) {
        jdbcTemplate.update("INSERT INTO simulation_model (id, tenant_id, name, source_type, built_in_case, format, "
                        + "object_key, sha256, size_bytes, bus_count, branch_count, generator_count, deleted, "
                        + "created_by, created_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                model.id(), model.tenantId(), model.name(), model.sourceType().name(),
                model.builtInCase() == null ? null : model.builtInCase().name(), model.format().name(),
                model.objectKey(), model.sha256(), model.sizeBytes(), model.busCount(), model.branchCount(),
                model.generatorCount(), model.deleted(), model.createdBy(), model.createdTime());
    }

    public Optional<ModelRow> findModelById(UUID id) {
        return jdbcTemplate.query("SELECT " + MODEL_COLUMNS + " FROM simulation_model WHERE id = ?", MODEL_MAPPER, id)
                .stream().findFirst();
    }

    public PageResult<ModelRow> listModels(UUID tenantId, int page, int size, ModelSourceType sourceType,
                                           ModelFormat format, boolean includeDeleted) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (!includeDeleted) {
            where.append(" AND deleted = false");
        }
        if (sourceType != null) {
            where.append(" AND source_type = ?");
            args.add(sourceType.name());
        }
        if (format != null) {
            where.append(" AND format = ?");
            args.add(format.name());
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM simulation_model" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<ModelRow> items = jdbcTemplate.query("SELECT " + MODEL_COLUMNS + " FROM simulation_model" + where
                + " ORDER BY created_time DESC, id DESC LIMIT ? OFFSET ?", MODEL_MAPPER, pageArgs.toArray());
        return new PageResult<>(items, total == null ? 0 : total);
    }

    public boolean softDeleteModel(UUID id, UUID tenantId) {
        return jdbcTemplate.update("UPDATE simulation_model SET deleted = true "
                + "WHERE id = ? AND tenant_id = ? AND deleted = false", id, tenantId) > 0;
    }

    // --- simulation_task + simulation_outbox ---

    @Transactional
    public void insertTaskWithOutbox(TaskRow task, OutboxRow outbox) {
        jdbcTemplate.update("INSERT INTO simulation_task (id, tenant_id, model_id, model_sha256, name, task_type, "
                        + "status, progress_percent, parameters_json, summary_json, result_object_key, result_sha256, "
                        + "diagram_sld_key, diagram_nad_key, error_code, error_reason, error_message, error_retryable, "
                        + "engine_json, trace_id, created_by, created_time, started_time, finished_time, duration_ms, "
                        + "updated_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.id(), task.tenantId(), task.modelId(), task.modelSha256(), task.name(), task.taskType().name(),
                task.status().name(), task.progressPercent(), task.parametersJson(), task.summaryJson(),
                task.resultObjectKey(), task.resultSha256(), task.diagramSldKey(), task.diagramNadKey(),
                task.errorCode(), task.errorReason(), task.errorMessage(), task.errorRetryable(), task.engineJson(),
                task.traceId(), task.createdBy(), task.createdTime(), task.startedTime(), task.finishedTime(),
                task.durationMs(), task.updatedTime());
        jdbcTemplate.update("INSERT INTO simulation_outbox (id, task_id, topic, message_key, payload_json, status, "
                        + "attempt, created_time, updated_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                outbox.id(), outbox.taskId(), outbox.topic(), outbox.messageKey(), outbox.payloadJson(),
                outbox.status(), outbox.attempt(), outbox.createdTime(), outbox.updatedTime());
    }

    /**
     * Sprint 4 / AC-21-4: cross-core duplicate protection. The idempotency binding row is inserted in
     * the same DB transaction as the task + outbox; the composite primary key
     * (tenant_id, user_id, route, key_hash) makes a concurrent duplicate from another core fail with a
     * unique violation, rolling back the whole transaction (no duplicate task, no duplicate outbox row).
     */
    @Transactional
    public void insertIdempotentTaskWithOutbox(TaskRow task, OutboxRow outbox, IdempotencyRow idempotency) {
        jdbcTemplate.update("INSERT INTO simulation_idempotency (tenant_id, user_id, route, key_hash, "
                        + "payload_hash, task_id, created_time) VALUES (?, ?, ?, ?, ?, ?, ?)",
                idempotency.tenantId(), idempotency.userId(), idempotency.route(), idempotency.keyHash(),
                idempotency.payloadHash(), idempotency.taskId(), idempotency.createdTime());
        insertTaskWithOutbox(task, outbox);
    }

    public Optional<IdempotencyRow> findIdempotency(UUID tenantId, UUID userId, String route, String keyHash) {
        List<IdempotencyRow> rows = jdbcTemplate.query(
                "SELECT tenant_id, user_id, route, key_hash, payload_hash, task_id, created_time "
                        + "FROM simulation_idempotency WHERE tenant_id = ? AND user_id = ? AND route = ? AND key_hash = ?",
                (rs, index) -> new IdempotencyRow(uuid(rs, "tenant_id"), uuid(rs, "user_id"), rs.getString("route"),
                        rs.getString("key_hash"), rs.getString("payload_hash"), uuid(rs, "task_id"),
                        rs.getLong("created_time")),
                tenantId, userId, route, keyHash);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /**
     * Sprint 4 / AC-21-6: claims unsent outbox rows with a row lock ({@code FOR UPDATE SKIP LOCKED}) so
     * only one live core instance re-publishes a given row. Claimed rows move to {@code SENDING} inside
     * the same transaction; a crashed claimer is reclaimed after the stale grace window.
     */
    @Transactional
    public List<OutboxRow> claimPendingOutbox(int limit, long now, long pendingGraceMs, long sendingStaleMs) {
        long pendingCutoff = now - pendingGraceMs;
        long sendingCutoff = now - sendingStaleMs;
        List<OutboxRow> rows = jdbcTemplate.query(
                "SELECT id, task_id, topic, message_key, payload_json, status, attempt, created_time, updated_time "
                        + "FROM simulation_outbox WHERE (status = 'PENDING' AND updated_time <= ?) "
                        + "OR (status = 'SENDING' AND updated_time <= ?) "
                        + "ORDER BY created_time ASC LIMIT ? FOR UPDATE SKIP LOCKED",
                (rs, index) -> new OutboxRow(uuid(rs, "id"), uuid(rs, "task_id"), rs.getString("topic"),
                        rs.getString("message_key"), rs.getString("payload_json"), rs.getString("status"),
                        rs.getInt("attempt"), rs.getLong("created_time"), rs.getLong("updated_time")),
                pendingCutoff, sendingCutoff, limit);
        if (rows.isEmpty()) {
            return rows;
        }
        for (OutboxRow row : rows) {
            jdbcTemplate.update("UPDATE simulation_outbox SET status = 'SENDING', attempt = attempt + 1, "
                    + "updated_time = ? WHERE id = ?", now, row.id());
        }
        return rows;
    }

    public Optional<TaskRow> findTaskById(UUID id) {
        return jdbcTemplate.query("SELECT " + TASK_COLUMNS + TASK_FROM + "WHERE t.id = ?", TASK_MAPPER, id)
                .stream().findFirst();
    }

    public PageResult<TaskRow> listTasks(UUID tenantId, int page, int size, SimulationTaskStatus status, UUID modelId) {
        return listTasks(tenantId, page, size, status, modelId, null, null, null);
    }

    /**
     * PBI-12 / AC-12-1 task search: tenant isolation plus optional {@code status}, {@code taskType},
     * {@code modelId} and inclusive {@code createdFrom}..{@code createdTo} epoch-millis bounds.
     */
    public PageResult<TaskRow> listTasks(UUID tenantId, int page, int size, SimulationTaskStatus status, UUID modelId,
                                         SimulationTaskType taskType, Long createdFrom, Long createdTo) {
        StringBuilder where = new StringBuilder(" WHERE t.tenant_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (status != null) {
            where.append(" AND t.status = ?");
            args.add(status.name());
        }
        if (modelId != null) {
            where.append(" AND t.model_id = ?");
            args.add(modelId);
        }
        if (taskType != null) {
            where.append(" AND t.task_type = ?");
            args.add(taskType.name());
        }
        if (createdFrom != null) {
            where.append(" AND t.created_time >= ?");
            args.add(createdFrom);
        }
        if (createdTo != null) {
            where.append(" AND t.created_time <= ?");
            args.add(createdTo);
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM simulation_task t" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<TaskRow> items = jdbcTemplate.query("SELECT " + TASK_COLUMNS + TASK_FROM + where
                + " ORDER BY t.created_time DESC, t.id DESC LIMIT ? OFFSET ?", TASK_MAPPER, pageArgs.toArray());
        return new PageResult<>(items, total == null ? 0 : total);
    }

    /**
     * PBI-12 / AC-12-7: active tasks whose wait/run time already exceeded the timeout. {@code RUNNING}
     * rows receive a +2s grace window so {@code simulation-service} gets to report first.
     */
    public List<TaskRow> listTimedOutActiveTasks(long pendingCutoff, long runningCutoff) {
        return jdbcTemplate.query("SELECT " + TASK_COLUMNS + TASK_FROM
                        + "WHERE (t.status = 'PENDING' AND t.created_time < ?) "
                        + "OR (t.status = 'RUNNING' AND COALESCE(t.started_time, t.created_time) < ?) "
                        + "ORDER BY t.created_time ASC",
                TASK_MAPPER, pendingCutoff, runningCutoff);
    }

    public long countActiveTasks(UUID tenantId) {
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM simulation_task "
                + "WHERE tenant_id = ? AND status IN ('PENDING','RUNNING')", Long.class, tenantId);
        return total == null ? 0 : total;
    }

    /**
     * Sprint 3 PBI-14 / AC-14-2: global cross-tenant in-flight task count ({@code PENDING} + {@code RUNNING}).
     */
    public long countGlobalActiveTasks() {
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM simulation_task "
                + "WHERE status IN ('PENDING','RUNNING')", Long.class);
        return total == null ? 0 : total;
    }

    /**
     * Sprint 3 PBI-13 / AC-13-9: recent terminal task durations (ascending/descending slice of up to {@code limit}
     * most recent {@code SUCCEEDED}/{@code FAILED}/{@code TIMEOUT} tasks with non-null {@code duration_ms}).
     */
    public List<Long> listRecentTerminalDurations(UUID tenantIdOrNull, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        if (tenantIdOrNull == null) {
            return jdbcTemplate.query(
                    "SELECT duration_ms FROM simulation_task "
                            + "WHERE status IN ('SUCCEEDED','FAILED','TIMEOUT') AND duration_ms IS NOT NULL "
                            + "ORDER BY COALESCE(finished_time, updated_time) DESC, id DESC LIMIT ?",
                    (rs, idx) -> rs.getLong("duration_ms"),
                    safeLimit);
        }
        return jdbcTemplate.query(
                "SELECT duration_ms FROM simulation_task "
                        + "WHERE tenant_id = ? AND status IN ('SUCCEEDED','FAILED','TIMEOUT') AND duration_ms IS NOT NULL "
                        + "ORDER BY COALESCE(finished_time, updated_time) DESC, id DESC LIMIT ?",
                (rs, idx) -> rs.getLong("duration_ms"),
                tenantIdOrNull, safeLimit);
    }

    /**
     * Applies a status transition unless the row is already terminal, never moves progress
     * backwards and never regresses RUNNING back to PENDING. Returns {@code false} when ignored.
     */
    public boolean updateStatusMonotonic(TaskRow task) {
        int updated = jdbcTemplate.update("UPDATE simulation_task SET status = ?, "
                        + "progress_percent = GREATEST(progress_percent, ?), summary_json = ?, result_object_key = ?, "
                        + "result_sha256 = ?, diagram_sld_key = ?, diagram_nad_key = ?, error_code = ?, error_reason = ?, "
                        + "error_message = ?, error_retryable = ?, engine_json = ?, trace_id = ?, started_time = ?, "
                        + "finished_time = ?, duration_ms = ?, updated_time = ? "
                        + "WHERE id = ? AND status NOT IN ('SUCCEEDED','FAILED','TIMEOUT','CANCELLED') "
                        + "AND (status <> 'RUNNING' OR ? <> 'PENDING')",
                task.status().name(), task.progressPercent(), task.summaryJson(), task.resultObjectKey(),
                task.resultSha256(), task.diagramSldKey(), task.diagramNadKey(), task.errorCode(), task.errorReason(),
                task.errorMessage(), task.errorRetryable(), task.engineJson(), task.traceId(), task.startedTime(),
                task.finishedTime(), task.durationMs(), task.updatedTime(), task.id(), task.status().name());
        return updated > 0;
    }

    public void updateOutboxStatus(UUID taskId, String status, int attempt) {
        jdbcTemplate.update("UPDATE simulation_outbox SET status = ?, attempt = ?, updated_time = ? WHERE task_id = ?",
                status, attempt, System.currentTimeMillis(), taskId);
    }

    // --- helpers ---

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null || value.isEmpty() ? null : UUID.fromString(value);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Boolean nullableBoolean(ResultSet rs, String column) throws SQLException {
        boolean value = rs.getBoolean(column);
        return rs.wasNull() ? null : value;
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public record PageResult<T>(List<T> items, long total) {
    }

    public record ModelRow(UUID id, UUID tenantId, String name, ModelSourceType sourceType, BuiltInCase builtInCase,
                           ModelFormat format, String objectKey, String sha256, long sizeBytes, int busCount,
                           int branchCount, int generatorCount, boolean deleted, UUID createdBy, long createdTime) {

        public GridModelResponse toResponse() {
            return new GridModelResponse(id.toString(), tenantId == null ? null : tenantId.toString(), name,
                    sourceType, builtInCase, format, objectKey, sha256, sizeBytes, busCount, branchCount,
                    generatorCount, deleted, Instant.ofEpochMilli(createdTime).toString());
        }
    }

    public record IdempotencyRow(UUID tenantId, UUID userId, String route, String keyHash, String payloadHash,
                                 UUID taskId, long createdTime) {
    }

    public record OutboxRow(UUID id, UUID taskId, String topic, String messageKey, String payloadJson, String status,
                            int attempt, long createdTime, long updatedTime) {
    }

    public record TaskRow(UUID id, UUID tenantId, UUID modelId, String modelSha256, String name,
                          SimulationTaskType taskType, SimulationTaskStatus status, int progressPercent,
                          String parametersJson, String summaryJson, String resultObjectKey, String resultSha256,
                          String diagramSldKey, String diagramNadKey, String errorCode, String errorReason,
                          String errorMessage, Boolean errorRetryable, String engineJson, String traceId,
                          UUID createdBy, long createdTime, Long startedTime, Long finishedTime, Long durationMs,
                          long updatedTime, ModelSourceType modelSourceType, ModelFormat modelFormat) {

        public SimulationTaskResponse toResponse() {
            return new SimulationTaskResponse(id.toString(), tenantId == null ? null : tenantId.toString(), name,
                    taskType, status, progressPercent, modelId == null ? null : modelId.toString(),
                    modelSourceType, modelFormat, modelSha256, parseNode(parametersJson),
                    createdBy == null ? null : createdBy.toString(), toIso(createdTime),
                    toIso(startedTime), toIso(finishedTime), durationMs, parseEngine(engineJson),
                    parseNode(summaryJson), errorPayload(), traceId);
        }

        public SimulationTaskStatusView toStatusView() {
            return new SimulationTaskStatusView(id.toString(), status, progressPercent, toIso(updatedTime), errorPayload());
        }

        private SimulationErrorPayload errorPayload() {
            if (errorCode == null && errorMessage == null) {
                return null;
            }
            return new SimulationErrorPayload(SimulationErrorCode.fromCode(errorCode), errorMessage,
                    Boolean.TRUE.equals(errorRetryable), errorReason, Map.of());
        }

        private static JsonNode parseNode(String json) {
            if (json == null || json.isBlank()) {
                return null;
            }
            try {
                return JacksonUtil.toJsonNode(json);
            } catch (RuntimeException e) {
                return null;
            }
        }

        private static EngineMetadata parseEngine(String json) {
            if (json == null || json.isBlank()) {
                return null;
            }
            try {
                return JacksonUtil.fromString(json, EngineMetadata.class);
            } catch (RuntimeException e) {
                return null;
            }
        }

        private static String toIso(Long epochMillis) {
            return epochMillis == null ? null : Instant.ofEpochMilli(epochMillis).toString();
        }
    }
}
