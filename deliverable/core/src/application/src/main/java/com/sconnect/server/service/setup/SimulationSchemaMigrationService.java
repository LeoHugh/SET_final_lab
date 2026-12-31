// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.service.setup;

import com.sconnect.server.queue.util.ScCoreComponent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.common.data.security.UserCredentials;
import com.sconnect.server.dao.user.UserService;

import java.util.List;

/**
 * PBI-01 Slice 1 startup guard: ensures the three simulation tables exist on databases that were
 * upgraded from 4.4.1 (in addition to the idempotent DDL in schema-entities.sql / 4.4.2.0 migration)
 * and idempotently seeds the default simulation engineer account for the default demo tenant.
 * Running {@link #migrate()} repeatedly never duplicates schema objects or users.
 */
@ScCoreComponent
@Service
@Profile("!install")
@Slf4j
public class SimulationSchemaMigrationService {

    public static final String DEFAULT_TENANT_ADMIN_EMAIL = "tenant@sconnect.org";
    public static final String DEFAULT_ENGINEER_EMAIL = "sim@sconnect.org";
    public static final String DEFAULT_ENGINEER_PASSWORD = "simulation";
    public static final long MIGRATION_ADVISORY_LOCK_KEY = 440502026L;
    public static final String MIGRATION_LOCK_SQL =
            "SELECT pg_advisory_xact_lock(" + MIGRATION_ADVISORY_LOCK_KEY + ")";

    public static final List<String> SCHEMA_STATEMENTS = List.of(
            """
            CREATE TABLE IF NOT EXISTS simulation_model (
                id uuid NOT NULL PRIMARY KEY,
                tenant_id uuid NOT NULL,
                name varchar(128) NOT NULL,
                source_type varchar(32) NOT NULL,
                built_in_case varchar(32),
                format varchar(32) NOT NULL,
                object_key varchar(512) NOT NULL,
                sha256 varchar(64) NOT NULL,
                size_bytes bigint NOT NULL,
                bus_count integer NOT NULL,
                branch_count integer NOT NULL,
                generator_count integer NOT NULL,
                deleted boolean NOT NULL DEFAULT false,
                created_by uuid,
                created_time bigint NOT NULL
            )""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_model_tenant_id ON simulation_model(tenant_id)""",
            """
            CREATE TABLE IF NOT EXISTS simulation_task (
                id uuid NOT NULL PRIMARY KEY,
                tenant_id uuid NOT NULL,
                model_id uuid NOT NULL,
                model_sha256 varchar(64) NOT NULL,
                name varchar(128) NOT NULL,
                task_type varchar(64) NOT NULL,
                status varchar(32) NOT NULL,
                progress_percent integer NOT NULL DEFAULT 0,
                parameters_json text NOT NULL,
                summary_json text,
                result_object_key varchar(512),
                result_sha256 varchar(64),
                diagram_sld_key varchar(512),
                diagram_nad_key varchar(512),
                error_code varchar(32),
                error_reason varchar(64),
                error_message text,
                error_retryable boolean,
                engine_json text,
                trace_id varchar(64) NOT NULL,
                created_by uuid,
                created_time bigint NOT NULL,
                started_time bigint,
                finished_time bigint,
                duration_ms bigint,
                updated_time bigint NOT NULL
            )""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_task_tenant_id ON simulation_task(tenant_id)""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_task_model_id ON simulation_task(model_id)""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_task_tenant_created_time ON simulation_task(tenant_id, created_time)""",
            """
            CREATE TABLE IF NOT EXISTS simulation_outbox (
                id uuid NOT NULL PRIMARY KEY,
                task_id uuid NOT NULL UNIQUE,
                topic varchar(128) NOT NULL,
                message_key varchar(64) NOT NULL,
                payload_json text NOT NULL,
                status varchar(32) NOT NULL,
                attempt integer NOT NULL DEFAULT 0,
                created_time bigint NOT NULL,
                updated_time bigint NOT NULL
            )""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_outbox_status ON simulation_outbox(status)""",
            """
            CREATE TABLE IF NOT EXISTS simulation_idempotency (
                tenant_id uuid NOT NULL,
                user_id uuid NOT NULL,
                route varchar(64) NOT NULL,
                key_hash varchar(64) NOT NULL,
                payload_hash varchar(64) NOT NULL,
                task_id uuid NOT NULL,
                created_time bigint NOT NULL,
                PRIMARY KEY (tenant_id, user_id, route, key_hash)
            )""",
            """
            CREATE INDEX IF NOT EXISTS idx_simulation_idempotency_task_id ON simulation_idempotency(task_id)"""
    );

    private final JdbcTemplate jdbcTemplate;
    private final UserService userService;
    private final BCryptPasswordEncoder passwordEncoder;

    public SimulationSchemaMigrationService(JdbcTemplate jdbcTemplate,
                                            UserService userService,
                                            BCryptPasswordEncoder passwordEncoder) {
        this.jdbcTemplate = jdbcTemplate;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void onApplicationReady() {
        migrate();
    }

    @Transactional
    public void migrate() {
        // Serialize concurrent cores on a transaction-scoped PostgreSQL advisory lock so the DDL
        // and the default engineer seed commit atomically in the same transaction.
        jdbcTemplate.queryForList(MIGRATION_LOCK_SQL);
        ensureSchema();
        seedDefaultSimulationEngineer();
    }

    public void ensureSchema() {
        for (String statement : SCHEMA_STATEMENTS) {
            jdbcTemplate.execute(statement);
        }
        log.info("Ensured {} simulation table/index DDL statements are present", SCHEMA_STATEMENTS.size());
    }

    public void seedDefaultSimulationEngineer() {
        User tenantAdmin = userService.findUserByEmail(TenantId.SYS_TENANT_ID, DEFAULT_TENANT_ADMIN_EMAIL);
        if (tenantAdmin == null) {
            log.info("Default tenant account '{}' is absent; skipping simulation engineer seed",
                    DEFAULT_TENANT_ADMIN_EMAIL);
            return;
        }
        User existing = userService.findUserByEmail(TenantId.SYS_TENANT_ID, DEFAULT_ENGINEER_EMAIL);
        if (existing != null) {
            log.info("Simulation engineer seed '{}' already exists; skipping", DEFAULT_ENGINEER_EMAIL);
            return;
        }
        TenantId tenantId = tenantAdmin.getTenantId();
        User engineer = new User();
        engineer.setAuthority(Authority.SIMULATION_ENGINEER);
        engineer.setEmail(DEFAULT_ENGINEER_EMAIL);
        engineer.setTenantId(tenantId);
        engineer = userService.saveUser(tenantId, engineer);
        UserCredentials credentials = userService.findUserCredentialsByUserId(TenantId.SYS_TENANT_ID, engineer.getId());
        credentials.setPassword(passwordEncoder.encode(DEFAULT_ENGINEER_PASSWORD));
        credentials.setEnabled(true);
        credentials.setActivateToken(null);
        userService.saveUserCredentials(TenantId.SYS_TENANT_ID, credentials);
        log.info("Seeded simulation engineer '{}' for tenant {}", DEFAULT_ENGINEER_EMAIL, tenantId);
    }
}
