// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.sconnect.rule.engine.api.MailService;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.audit.ActionType;
import com.sconnect.server.common.data.exception.SconnectErrorCode;
import com.sconnect.server.common.data.exception.SconnectException;
import com.sconnect.server.common.data.group.EntityGroup;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.entitiy.ScLogEntityActionService;
import com.sconnect.server.service.entitiy.user.DefaultUserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.service.security.system.SystemSecurityService;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultUserServiceSimulationTest {

    private static final TenantId TENANT_A = TenantId.fromUUID(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final TenantId TENANT_B = TenantId.fromUUID(UUID.fromString("22222222-2222-2222-2222-222222222222"));

    private UserService userService;
    private ScLogEntityActionService auditLog;
    private DefaultUserService service;

    @BeforeEach
    void setUp() {
        userService = mock(UserService.class);
        auditLog = mock(ScLogEntityActionService.class);
        service = new DefaultUserService(userService, mock(MailService.class), mock(SystemSecurityService.class));
        ReflectionTestUtils.setField(service, "logEntityActionService", auditLog);
    }

    private SecurityUser caller(Authority authority, TenantId tenantId) {
        SecurityUser caller = new SecurityUser(new UserId(UUID.randomUUID()));
        caller.setAuthority(authority);
        caller.setTenantId(tenantId);
        caller.setEmail("caller@sconnect.org");
        return caller;
    }

    private User engineer(TenantId tenantId) {
        User user = new User();
        user.setAuthority(Authority.SIMULATION_ENGINEER);
        user.setEmail("sim@sconnect.org");
        user.setTenantId(tenantId);
        return user;
    }

    @Test
    void tenantAdminCanAssignEngineerInOwnTenant() throws Exception {
        SecurityUser tenantAdmin = caller(Authority.TENANT_ADMIN, TENANT_A);
        User engineer = engineer(TENANT_A);
        when(userService.saveUser(eq(TENANT_A), any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(1);
            saved.setId(new UserId(UUID.randomUUID()));
            return saved;
        });

        User saved = service.save(TENANT_A, null, Authority.TENANT_ADMIN, engineer, false, null,
                Collections.<EntityGroup>emptyList(), tenantAdmin);

        assertThat(saved.getAuthority()).isEqualTo(Authority.SIMULATION_ENGINEER);
        verify(userService).saveUser(eq(TENANT_A), eq(engineer));
    }

    @Test
    void tenantAdminCrossTenantEngineerAssignmentIsRejectedAndAudited() {
        SecurityUser tenantAdmin = caller(Authority.TENANT_ADMIN, TENANT_A);
        User engineer = engineer(TENANT_B);

        assertThatThrownBy(() -> service.save(TENANT_A, null, Authority.TENANT_ADMIN, engineer, false, null,
                Collections.<EntityGroup>emptyList(), tenantAdmin))
                .isInstanceOf(SconnectException.class)
                .satisfies(e -> assertThat(((SconnectException) e).getErrorCode())
                        .isEqualTo(SconnectErrorCode.PERMISSION_DENIED))
                .hasMessageContaining("Cross-tenant");

        verify(userService, never()).saveUser(any(), any());
        verify(auditLog).logEntityAction(eq(TENANT_A), any(), eq(engineer), eq(ActionType.ADDED),
                eq(tenantAdmin), any(SconnectException.class));
    }

    @Test
    void sysAdminCanAssignEngineerAcrossTenants() throws Exception {
        SecurityUser sysAdmin = caller(Authority.SYS_ADMIN, TenantId.SYS_TENANT_ID);
        User engineer = engineer(TENANT_B);
        when(userService.saveUser(eq(TENANT_B), any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(1);
            saved.setId(new UserId(UUID.randomUUID()));
            return saved;
        });

        User saved = service.save(TENANT_B, null, Authority.SYS_ADMIN, engineer, false, null,
                Collections.<EntityGroup>emptyList(), sysAdmin);

        assertThat(saved.getTenantId()).isEqualTo(TENANT_B);
        verify(userService).saveUser(eq(TENANT_B), eq(engineer));
    }

    @Test
    void nonAdminCannotAssignEngineerAuthority() {
        SecurityUser customerUser = caller(Authority.CUSTOMER_USER, TENANT_A);
        User engineer = engineer(TENANT_A);

        assertThatThrownBy(() -> service.save(TENANT_A, null, Authority.CUSTOMER_USER, engineer, false, null,
                Collections.<EntityGroup>emptyList(), customerUser))
                .isInstanceOf(SconnectException.class)
                .hasMessageContaining("Only system or tenant administrator");

        verify(userService, never()).saveUser(any(), any());
        verify(auditLog).logEntityAction(eq(TENANT_A), any(), eq(engineer), eq(ActionType.ADDED),
                eq(customerUser), any(SconnectException.class));
    }

    @Test
    void customerUserCreationByTenantAdminIsUnchanged() throws Exception {
        SecurityUser tenantAdmin = caller(Authority.TENANT_ADMIN, TENANT_A);
        User customerUser = new User();
        customerUser.setAuthority(Authority.CUSTOMER_USER);
        customerUser.setEmail("customer@sconnect.org");
        customerUser.setTenantId(TENANT_A);
        when(userService.saveUser(eq(TENANT_A), any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(1);
            saved.setId(new UserId(UUID.randomUUID()));
            return saved;
        });

        User saved = service.save(TENANT_A, null, Authority.TENANT_ADMIN, customerUser, false, null,
                (List<EntityGroup>) null, tenantAdmin);

        assertThat(saved.getAuthority()).isEqualTo(Authority.CUSTOMER_USER);
        verify(userService).saveUser(eq(TENANT_A), eq(customerUser));
    }
}
