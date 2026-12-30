// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.common.data.security.UserCredentials;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.setup.SimulationSchemaMigrationService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SimulationSchemaMigrationServiceTest {

    private static final TenantId DEFAULT_TENANT =
            TenantId.fromUUID(UUID.fromString("11111111-1111-1111-1111-111111111111"));

    @Test
    void ensureSchemaIsIdempotentAndCoversAllThreeSimulationTables() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        SimulationSchemaMigrationService service = new SimulationSchemaMigrationService(
                jdbcTemplate, mock(UserService.class), mock(BCryptPasswordEncoder.class));

        service.ensureSchema();
        service.ensureSchema();

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(SimulationSchemaMigrationService.SCHEMA_STATEMENTS.size() * 2))
                .execute(sqlCaptor.capture());
        List<String> executed = sqlCaptor.getAllValues();
        String all = executed.stream().collect(Collectors.joining("\n"));

        assertThat(all).contains("CREATE TABLE IF NOT EXISTS simulation_model");
        assertThat(all).contains("CREATE TABLE IF NOT EXISTS simulation_task");
        assertThat(all).contains("CREATE TABLE IF NOT EXISTS simulation_outbox");
        assertThat(all).contains("CREATE INDEX IF NOT EXISTS");
        assertThat(executed).allSatisfy(statement ->
                assertThat(statement).contains("IF NOT EXISTS"));
    }

    @Test
    void migrateSeedsDefaultEngineerOnceAndRepeatsWithoutConflict() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        UserService userService = mock(UserService.class);
        BCryptPasswordEncoder passwordEncoder = mock(BCryptPasswordEncoder.class);
        when(passwordEncoder.encode(SimulationSchemaMigrationService.DEFAULT_ENGINEER_PASSWORD))
                .thenReturn("encoded-password");

        User tenantAdmin = new User();
        tenantAdmin.setAuthority(Authority.TENANT_ADMIN);
        tenantAdmin.setTenantId(DEFAULT_TENANT);
        tenantAdmin.setEmail(SimulationSchemaMigrationService.DEFAULT_TENANT_ADMIN_EMAIL);

        AtomicReference<User> engineerStore = new AtomicReference<>();
        when(userService.findUserByEmail(TenantId.SYS_TENANT_ID,
                SimulationSchemaMigrationService.DEFAULT_TENANT_ADMIN_EMAIL)).thenReturn(tenantAdmin);
        when(userService.findUserByEmail(TenantId.SYS_TENANT_ID,
                SimulationSchemaMigrationService.DEFAULT_ENGINEER_EMAIL))
                .thenAnswer(invocation -> engineerStore.get());
        when(userService.saveUser(eq(DEFAULT_TENANT), any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(1);
            saved.setId(new UserId(UUID.randomUUID()));
            engineerStore.set(saved);
            return saved;
        });
        when(userService.findUserCredentialsByUserId(eq(TenantId.SYS_TENANT_ID), any(UserId.class)))
                .thenAnswer(invocation -> {
                    UserCredentials credentials = new UserCredentials();
                    credentials.setUserId(invocation.getArgument(1));
                    return credentials;
                });

        SimulationSchemaMigrationService service = new SimulationSchemaMigrationService(
                jdbcTemplate, userService, passwordEncoder);

        service.migrate();
        service.migrate();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userService, times(1)).saveUser(eq(DEFAULT_TENANT), userCaptor.capture());
        User seeded = userCaptor.getValue();
        assertThat(seeded.getAuthority()).isEqualTo(Authority.SIMULATION_ENGINEER);
        assertThat(seeded.getEmail()).isEqualTo(SimulationSchemaMigrationService.DEFAULT_ENGINEER_EMAIL);
        assertThat(seeded.getTenantId()).isEqualTo(DEFAULT_TENANT);

        ArgumentCaptor<UserCredentials> credentialsCaptor = ArgumentCaptor.forClass(UserCredentials.class);
        verify(userService, times(1)).saveUserCredentials(eq(TenantId.SYS_TENANT_ID), credentialsCaptor.capture());
        UserCredentials credentials = credentialsCaptor.getValue();
        assertThat(credentials.getPassword()).isEqualTo("encoded-password");
        assertThat(credentials.isEnabled()).isTrue();
        assertThat(credentials.getActivateToken()).isNull();

        verify(passwordEncoder, times(1))
                .encode(SimulationSchemaMigrationService.DEFAULT_ENGINEER_PASSWORD);
    }

    @Test
    void migrateSkipsSeedingWhenDefaultTenantIsAbsent() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        UserService userService = mock(UserService.class);
        when(userService.findUserByEmail(TenantId.SYS_TENANT_ID,
                SimulationSchemaMigrationService.DEFAULT_TENANT_ADMIN_EMAIL)).thenReturn(null);

        SimulationSchemaMigrationService service = new SimulationSchemaMigrationService(
                jdbcTemplate, userService, mock(BCryptPasswordEncoder.class));
        service.migrate();

        verify(userService, times(0)).saveUser(any(), any());
        verify(jdbcTemplate, times(SimulationSchemaMigrationService.SCHEMA_STATEMENTS.size()))
                .execute(anyString());
    }

    @Test
    void applicationReadyHandlerIsTransactionalAndAcquiresAdvisoryLockBeforeMigrate() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        UserService userService = mock(UserService.class);
        when(userService.findUserByEmail(TenantId.SYS_TENANT_ID,
                SimulationSchemaMigrationService.DEFAULT_TENANT_ADMIN_EMAIL)).thenReturn(null);
        SimulationSchemaMigrationService service = new SimulationSchemaMigrationService(
                jdbcTemplate, userService, mock(BCryptPasswordEncoder.class));

        assertThat(SimulationSchemaMigrationService.class.getMethod("onApplicationReady")
                .isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(SimulationSchemaMigrationService.class.getMethod("migrate")
                .isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(SimulationSchemaMigrationService.MIGRATION_LOCK_SQL)
                .isEqualTo("SELECT pg_advisory_xact_lock("
                        + SimulationSchemaMigrationService.MIGRATION_ADVISORY_LOCK_KEY + ")");

        service.onApplicationReady();

        org.mockito.InOrder order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate).queryForList(SimulationSchemaMigrationService.MIGRATION_LOCK_SQL);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        order.verify(jdbcTemplate, times(SimulationSchemaMigrationService.SCHEMA_STATEMENTS.size()))
                .execute(sqlCaptor.capture());
        assertThat(sqlCaptor.getAllValues())
                .containsExactlyElementsOf(SimulationSchemaMigrationService.SCHEMA_STATEMENTS);
    }

    @Test
    void schemaFilesAreIdempotentAndMirrored() throws IOException {
        Path applicationDir = locateApplicationModuleDir();
        Path schemaEntities = applicationDir.resolve("../dao/src/main/resources/sql/schema-entities.sql").normalize();
        Path migration = applicationDir.resolve("src/main/data/upgrade/lts/4.4.2.0/schema_update.sql");

        String entitiesSql = Files.readString(schemaEntities);
        String migrationSql = Files.readString(migration);

        assertThat(entitiesSql).contains("CREATE TABLE IF NOT EXISTS simulation_model",
                "CREATE TABLE IF NOT EXISTS simulation_task",
                "CREATE TABLE IF NOT EXISTS simulation_outbox");
        assertThat(migrationSql).contains("CREATE TABLE IF NOT EXISTS simulation_model",
                "CREATE TABLE IF NOT EXISTS simulation_task",
                "CREATE TABLE IF NOT EXISTS simulation_outbox");

        for (String table : List.of("simulation_model", "simulation_task", "simulation_outbox")) {
            assertThat(migrationSql).contains("CREATE TABLE IF NOT EXISTS " + table);
            assertThat(entitiesSql).contains("CREATE TABLE IF NOT EXISTS " + table);
        }
        assertThat(migrationSql).doesNotContain("CREATE TABLE simulation_");
        assertThat(migrationSql).doesNotContain("CREATE INDEX idx_");
        assertThat(entitiesSql).doesNotContain("CREATE TABLE simulation_model");
        assertThat(entitiesSql).doesNotContain("CREATE TABLE simulation_task");
        assertThat(entitiesSql).doesNotContain("CREATE TABLE simulation_outbox");

        // The idempotent DDL tail in both files must be the same list of statements.
        assertThat(extractStatementsFrom(entitiesSql, "CREATE TABLE IF NOT EXISTS simulation_model"))
                .isEqualTo(extractStatementsFrom(migrationSql, "CREATE TABLE IF NOT EXISTS simulation_model"));
    }

    private static Path locateApplicationModuleDir() {
        Path candidate = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && candidate != null; i++) {
            if (Files.exists(candidate.resolve("src/main/data/upgrade/lts/4.4.2.0/schema_update.sql"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Unable to locate core application module directory");
    }

    private static List<String> extractStatementsFrom(String sql, String firstStatementMarker) {
        int index = sql.lastIndexOf(firstStatementMarker);
        assertThat(index).isGreaterThanOrEqualTo(0);
        String tail = sql.substring(index);
        String withoutComments = tail.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .collect(Collectors.joining("\n"));
        return Arrays.stream(withoutComments.split(";"))
                .map(statement -> statement.trim().replaceAll("\\s+", " "))
                .filter(statement -> !statement.isEmpty())
                .toList();
    }
}
