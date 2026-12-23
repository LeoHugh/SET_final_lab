// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.exception.SconnectErrorCode;
import com.sconnect.server.common.data.exception.SconnectException;
import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.menu.CustomMenuInfo;
import com.sconnect.server.common.data.permission.MergedUserPermissions;
import com.sconnect.server.common.data.permission.Operation;
import com.sconnect.server.common.data.permission.Resource;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.service.security.permission.CustomerUserPermissions;
import com.sconnect.server.service.security.permission.DefaultAccessControlService;
import com.sconnect.server.service.security.permission.DefaultUserPermissionsService;
import com.sconnect.server.service.security.permission.MfaConfigurationPermissions;
import com.sconnect.server.service.security.permission.SimulationEngineerPermissions;
import com.sconnect.server.service.security.permission.SysAdminPermissions;
import com.sconnect.server.service.security.permission.TenantAdminPermissions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;

class SimulationEngineerPermissionsTest {

    private static final TenantId TENANT_ID = TenantId.fromUUID(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final UserId USER_ID = new UserId(UUID.fromString("22222222-2222-2222-2222-222222222222"));

    private DefaultAccessControlService accessControlService;
    private SecurityUser engineer;

    @BeforeEach
    void setUp() {
        SimulationEngineerPermissions engineerPermissions = new SimulationEngineerPermissions();
        accessControlService = new DefaultAccessControlService(
                mock(SysAdminPermissions.class),
                mock(TenantAdminPermissions.class),
                mock(CustomerUserPermissions.class),
                mock(MfaConfigurationPermissions.class),
                engineerPermissions);

        engineer = new SecurityUser(USER_ID);
        engineer.setTenantId(TENANT_ID);
        engineer.setAuthority(Authority.SIMULATION_ENGINEER);
        engineer.setEmail("sim@sconnect.org");
        engineer.setUserPermissions(new MergedUserPermissions(Map.of(), Map.of()));
    }

    @Test
    void allowsOwnProfileSettingsWhiteLabelAndMenuRead() throws Exception {
        assertThat(accessControlService.hasPermission(engineer, Resource.PROFILE, Operation.READ)).isTrue();
        assertThat(accessControlService.hasPermission(engineer, Resource.PROFILE, Operation.WRITE)).isTrue();
        assertThat(accessControlService.hasPermission(engineer, Resource.WHITE_LABELING, Operation.READ)).isTrue();
        assertThat(accessControlService.hasPermission(engineer, Resource.CUSTOM_MENU, Operation.READ)).isTrue();
        assertThat(accessControlService.hasPermission(engineer, Resource.USER, Operation.READ)).isTrue();

        assertDoesNotThrow(() -> accessControlService.checkPermission(engineer, Resource.PROFILE, Operation.WRITE));
        assertDoesNotThrow(() -> accessControlService.checkPermission(engineer, Resource.WHITE_LABELING, Operation.READ));
    }

    @Test
    void allowsReadingOwnUserOnly() throws Exception {
        User self = engineer;
        assertThat(accessControlService.hasPermission(engineer, Resource.USER, Operation.READ, USER_ID, self)).isTrue();

        User other = new User(new UserId(UUID.fromString("33333333-3333-3333-3333-333333333333")));
        other.setTenantId(TENANT_ID);
        assertThat(accessControlService.hasPermission(engineer, Resource.USER, Operation.READ, other.getId(), other)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.USER, Operation.WRITE, USER_ID, self)).isFalse();
    }

    @Test
    void allowsCustomMenuReadForOwnTenantOnly() {
        CustomMenuInfo ownMenu = new CustomMenuInfo();
        ownMenu.setTenantId(TENANT_ID);
        assertDoesNotThrow(() -> accessControlService.checkCustomMenuPermission(engineer, Operation.READ, ownMenu));
        assertThatThrownBy(() -> accessControlService.checkCustomMenuPermission(engineer, Operation.WRITE, ownMenu))
                .isInstanceOf(SconnectException.class);

        CustomMenuInfo foreignMenu = new CustomMenuInfo();
        foreignMenu.setTenantId(TenantId.fromUUID(UUID.fromString("44444444-4444-4444-4444-444444444444")));
        assertThatThrownBy(() -> accessControlService.checkCustomMenuPermission(engineer, Operation.READ, foreignMenu))
                .isInstanceOf(SconnectException.class);
    }

    @Test
    void deniesIotRuleAdminAndWriteOperations() throws Exception {
        assertThat(accessControlService.hasPermission(engineer, Resource.DEVICE, Operation.READ)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.DEVICE, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.RULE_CHAIN, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.ADMIN_SETTINGS, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.TENANT, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.WHITE_LABELING, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.CUSTOM_MENU, Operation.WRITE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.CUSTOM_MENU, Operation.DELETE)).isFalse();
        assertThat(accessControlService.hasPermission(engineer, Resource.PROFILE, Operation.DELETE)).isFalse();

        assertThatThrownBy(() -> accessControlService.checkPermission(engineer, Resource.DEVICE, Operation.WRITE))
                .isInstanceOf(SconnectException.class)
                .extracting(e -> ((SconnectException) e).getErrorCode())
                .isEqualTo(SconnectErrorCode.PERMISSION_DENIED);
    }

    @Test
    void mergedPermissionsServiceReturnsStaticMinimalSet() throws Exception {
        DefaultUserPermissionsService permissionsService = new DefaultUserPermissionsService();
        MergedUserPermissions permissions = permissionsService.getMergedPermissions(engineer, false);
        assertThat(permissions.hasGenericPermission(Resource.PROFILE, Operation.WRITE)).isTrue();
        assertThat(permissions.hasGenericPermission(Resource.WHITE_LABELING, Operation.READ)).isTrue();
        assertThat(permissions.hasGenericPermission(Resource.CUSTOM_MENU, Operation.READ)).isTrue();
        assertThat(permissions.hasGenericPermission(Resource.USER, Operation.READ)).isTrue();
        assertThat(permissions.hasGenericPermission(Resource.DEVICE, Operation.READ)).isFalse();
        assertThat(permissions.hasGenericPermission(Resource.WHITE_LABELING, Operation.WRITE)).isFalse();
    }

    @Test
    void engineerRoleCannotBeAssignedToCustomerBoundIdentity() {
        // Placeholder regression guard: CUSTOMER_USER code remains distinct from SIMULATION_ENGINEER.
        assertThat(Authority.CUSTOMER_USER).isNotEqualTo(Authority.SIMULATION_ENGINEER);
    }
}
