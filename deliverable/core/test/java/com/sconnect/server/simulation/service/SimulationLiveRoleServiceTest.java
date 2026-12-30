// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sprint 4 (4.4.5) PBI-21 / AC-21-2 1:1 unit tests for cross-core authority resolution:
 * local overrides are not authoritative in cluster mode, revocation from shared state is
 * immediately visible on every node and missing authority fails closed.
 */
class SimulationLiveRoleServiceTest {

    private static final UUID USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static SimulationReplicaDiscovery clusterOn() {
        return new SimulationReplicaDiscovery(Map.of("SC_SIM_CLUSTER_ENABLED", "true"));
    }

    private static SimulationReplicaDiscovery clusterOff() {
        return new SimulationReplicaDiscovery(Map.of());
    }

    private static SimulationSharedAuthorityStore disabledStore() {
        return new SimulationSharedAuthorityStore(new SimulationSharedRedisClient(Map.of()));
    }

    private static SecurityUser jwtUser(UUID userId, Authority authority) {
        User u = new User(new UserId(userId));
        u.setTenantId(TenantId.fromUUID(TENANT_ID));
        u.setAuthority(authority);
        return new SecurityUser(u, true, null, null);
    }

    private static User persistedUser(Authority authority) {
        User u = new User(new UserId(USER_ID));
        u.setTenantId(TenantId.fromUUID(TENANT_ID));
        u.setAuthority(authority);
        return u;
    }

    @Test
    void clusterRevocationFromSharedDbAppliesImmediatelyAndIgnoresLocalOverride() {
        UserService userService = mock(UserService.class);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID)))
                .thenReturn(persistedUser(Authority.CUSTOMER_USER));
        SimulationLiveRoleService service = new SimulationLiveRoleService(
                userService, clusterOn(), disabledStore());

        // Local override must not resurrect the revoked role in cluster mode.
        service.recordAuthorityChange(USER_ID, Authority.SIMULATION_ENGINEER);
        SecurityUser oldJwt = jwtUser(USER_ID, Authority.SIMULATION_ENGINEER);

        assertThat(service.resolveLiveAuthority(oldJwt)).isEqualTo(Authority.CUSTOMER_USER);
        assertThatThrownBy(() -> service.assertCanWriteSimulation(oldJwt))
                .isInstanceOf(CoreSimulationException.class)
                .satisfies(e -> assertThat(((CoreSimulationException) e).getHttpStatus()).isEqualTo(403));
        assertThatThrownBy(() -> service.assertCanReadSimulation(oldJwt))
                .isInstanceOf(CoreSimulationException.class);
    }

    @Test
    void clusterGrantFromSharedDbRestoresWriteAccess() {
        UserService userService = mock(UserService.class);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID)))
                .thenReturn(persistedUser(Authority.SIMULATION_ENGINEER));
        SimulationLiveRoleService service = new SimulationLiveRoleService(
                userService, clusterOn(), disabledStore());
        SecurityUser oldJwt = jwtUser(USER_ID, Authority.CUSTOMER_USER);

        assertThat(service.resolveLiveAuthority(oldJwt)).isEqualTo(Authority.SIMULATION_ENGINEER);
        service.assertCanWriteSimulation(oldJwt);
    }

    @Test
    void clusterFailsClosedWhenUserNotFoundOrLookupFails() {
        UserService missing = mock(UserService.class);
        when(missing.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID))).thenReturn(null);
        SimulationLiveRoleService missingService = new SimulationLiveRoleService(
                missing, clusterOn(), disabledStore());
        SecurityUser jwt = jwtUser(USER_ID, Authority.SIMULATION_ENGINEER);

        assertThat(missingService.resolveLiveAuthority(jwt)).isNull();
        assertThatThrownBy(() -> missingService.assertCanReadSimulation(jwt))
                .isInstanceOf(CoreSimulationException.class)
                .satisfies(e -> assertThat(((CoreSimulationException) e).getHttpStatus()).isEqualTo(403));

        UserService broken = mock(UserService.class);
        when(broken.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID)))
                .thenThrow(new IllegalStateException("db down"));
        SimulationLiveRoleService brokenService = new SimulationLiveRoleService(
                broken, clusterOn(), disabledStore());
        assertThat(brokenService.resolveLiveAuthority(jwt)).isNull();
        assertThatThrownBy(() -> brokenService.assertCanWriteSimulation(jwt))
                .isInstanceOf(CoreSimulationException.class);
    }

    @Test
    void clusterConsultsSharedMarkerFirstAndPublishesTransitions() {
        UserService userService = mock(UserService.class);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID)))
                .thenReturn(persistedUser(Authority.SIMULATION_ENGINEER));
        SimulationSharedAuthorityStore store = mock(SimulationSharedAuthorityStore.class);
        when(store.lookupAuthority(USER_ID)).thenReturn(Optional.of(Authority.CUSTOMER_USER));
        SimulationLiveRoleService service = new SimulationLiveRoleService(userService, clusterOn(), store);

        assertThat(service.resolveLiveAuthority(jwtUser(USER_ID, Authority.SIMULATION_ENGINEER)))
                .isEqualTo(Authority.CUSTOMER_USER);
        verify(store).lookupAuthority(USER_ID);

        service.recordAuthorityChange(USER_ID, Authority.CUSTOMER_USER);
        verify(store).recordAuthority(USER_ID, Authority.CUSTOMER_USER);
    }

    @Test
    void nonClusterModeKeepsLocalOverrideCompatibility() {
        UserService userService = mock(UserService.class);
        when(userService.findUserById(TenantId.SYS_TENANT_ID, new UserId(USER_ID))).thenReturn(null);
        SimulationLiveRoleService service = new SimulationLiveRoleService(
                userService, clusterOff(), disabledStore());
        service.recordAuthorityChange(USER_ID, Authority.SIMULATION_ENGINEER);

        assertThat(service.resolveLiveAuthority(jwtUser(USER_ID, Authority.CUSTOMER_USER)))
                .isEqualTo(Authority.SIMULATION_ENGINEER);

        // Without override the legacy JWT authority fallback applies.
        SecurityUser other = jwtUser(UUID.randomUUID(), Authority.SIMULATION_ENGINEER);
        assertThat(service.resolveLiveAuthority(other)).isEqualTo(Authority.SIMULATION_ENGINEER);
    }
}
