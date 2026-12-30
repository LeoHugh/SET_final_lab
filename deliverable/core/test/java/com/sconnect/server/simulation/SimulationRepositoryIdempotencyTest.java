// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.IdempotencyRow;
import com.sconnect.server.simulation.dao.SimulationRepository.OutboxRow;
import com.sconnect.server.simulation.dao.SimulationRepository.TaskRow;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskStatus;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationTaskType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulationRepositoryIdempotencyTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TASK = UUID.fromString("55555555-5555-5555-5555-555555555555");

    @Test
    void idempotentInsertWritesBindingTaskAndOutboxInOneTransaction() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        SimulationRepository repository = new SimulationRepository(jdbcTemplate);
        TaskRow task = new TaskRow(TASK, TENANT, UUID.randomUUID(), "sha", "name", SimulationTaskType.LOAD_FLOW,
                SimulationTaskStatus.PENDING, 0, "{}", null, null, null, null, null, null, null, null, null,
                null, "trace", USER, 1L, null, null, null, 1L, null, null);
        OutboxRow outbox = new OutboxRow(UUID.randomUUID(), TASK, "sim.task.req", TASK.toString(), "{}",
                "PENDING", 0, 1L, 1L);
        IdempotencyRow idem = new IdempotencyRow(TENANT, USER, "POST /api/simulation/tasks",
                "keyhash", "payloadhash", TASK, 1L);

        repository.insertIdempotentTaskWithOutbox(task, outbox, idem);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        InOrder order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate, times(3)).update(sql.capture(), org.mockito.ArgumentMatchers.any(Object[].class));
        assertThat(sql.getAllValues().get(0)).contains("INSERT INTO simulation_idempotency");
        assertThat(sql.getAllValues().get(1)).contains("INSERT INTO simulation_task");
        assertThat(sql.getAllValues().get(2)).contains("INSERT INTO simulation_outbox");
    }

    @Test
    void claimPendingOutboxMarksRowsSendingAndUsesSkipLocked() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        SimulationRepository repository = new SimulationRepository(jdbcTemplate);
        OutboxRow claimed = new OutboxRow(UUID.randomUUID(), TASK, "sim.task.req", TASK.toString(), "{}",
                "PENDING", 0, 1L, 1L);
        when(jdbcTemplate.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<OutboxRow>>any(),
                eq(9500L), eq(9000L), eq(20))).thenReturn(List.of(claimed));

        List<OutboxRow> rows = repository.claimPendingOutbox(20, 10000L, 500L, 1000L);

        assertThat(rows).hasSize(1);
        ArgumentCaptor<String> selectSql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(selectSql.capture(), org.mockito.ArgumentMatchers.<RowMapper<OutboxRow>>any(),
                eq(9500L), eq(9000L), eq(20));
        assertThat(selectSql.getValue()).contains("FOR UPDATE SKIP LOCKED");
        ArgumentCaptor<Object> updatedTime = ArgumentCaptor.forClass(Object.class);
        verify(jdbcTemplate).update(anyString(), updatedTime.capture(), eq(claimed.id()));
        assertThat(updatedTime.getValue()).isEqualTo(10000L);
    }

    @Test
    void findIdempotencyReturnsEmptyWhenAbsent() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        SimulationRepository repository = new SimulationRepository(jdbcTemplate);
        when(jdbcTemplate.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<IdempotencyRow>>any(),
                eq(TENANT), eq(USER), eq("route"), eq("kh"))).thenReturn(List.of());

        Optional<IdempotencyRow> found = repository.findIdempotency(TENANT, USER, "route", "kh");

        assertThat(found).isEmpty();
    }
}
