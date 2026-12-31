// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.config.SimulationReplicaDiscovery;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces real-time role revocation and grant visibility on {@code /api/simulation/**} (PBI-13 / AC-13-3).
 * Whenever a user's {@code SIMULATION_ENGINEER} role is revoked via governance, already-issued JWTs are
 * rejected immediately with {@code 403 SIM-403-001} on the very next request without waiting for token expiry.
 *
 * <p>Sprint 4 (4.4.5) PBI-21 / AC-21-2: when {@code SC_SIM_CLUSTER_ENABLED=true} the node-local
 * {@code liveOverrides} map is no longer authoritative. Authority is resolved from the shared
 * sim-redis revocation marker (when configured) followed by the shared main DB via {@link UserService};
 * when the user cannot be resolved the request fails closed ({@code 403 SIM-403-001}). This makes a
 * revocation performed on any core node effective on every core node from the user's next request.</p>
 */
@ScCoreComponent
@Service
public class SimulationLiveRoleService {

    private static final Logger log = LoggerFactory.getLogger(SimulationLiveRoleService.class);

    private final UserService userService;
    private final SimulationReplicaDiscovery discovery;
    private final SimulationSharedAuthorityStore sharedStore;
    private final Map<UUID, Authority> liveOverrides = new ConcurrentHashMap<>();

    @Autowired
    public SimulationLiveRoleService(UserService userService) {
        this(userService, new SimulationReplicaDiscovery(), new SimulationSharedAuthorityStore());
    }

    public SimulationLiveRoleService(UserService userService,
                                     SimulationReplicaDiscovery discovery,
                                     SimulationSharedAuthorityStore sharedStore) {
        this.userService = userService;
        this.discovery = discovery == null ? new SimulationReplicaDiscovery() : discovery;
        this.sharedStore = sharedStore == null ? new SimulationSharedAuthorityStore() : sharedStore;
    }

    private boolean isClusterMode() {
        return discovery.isClusterEnabled();
    }

    /**
     * Records an authority transition. Persists a shared revocation/grant marker (dedicated sim-redis
     * when configured) so peer core nodes observe it on the next request; the in-memory override is
     * only written in non-cluster mode to keep single-node compatibility.
     */
    public void recordAuthorityChange(UUID userId, Authority newAuthority) {
        if (userId == null || newAuthority == null) {
            return;
        }
        sharedStore.recordAuthority(userId, newAuthority);
        if (!isClusterMode()) {
            liveOverrides.put(userId, newAuthority);
        }
    }

    public Authority resolveLiveAuthority(SecurityUser user) {
        if (user == null) {
            return null;
        }
        UserId id = user.getId();
        if (isClusterMode()) {
            return resolveClusterAuthority(id);
        }
        if (id != null) {
            Authority override = liveOverrides.get(id.getId());
            if (override != null) {
                return override;
            }
            if (userService != null) {
                User persisted = userService.findUserById(TenantId.SYS_TENANT_ID, id);
                if (persisted != null && persisted.getAuthority() != null) {
                    return persisted.getAuthority();
                }
            }
        }
        return user.getAuthority();
    }

    /**
     * Cluster authority resolution: node-local state is ignored. Shared marker first (fast cross-node
     * revocation), then shared DB. Missing user/authority fails closed by returning {@code null}.
     */
    private Authority resolveClusterAuthority(UserId id) {
        if (id == null || id.getId() == null) {
            return null;
        }
        UUID userId = id.getId();
        Optional<Authority> marker = sharedStore.lookupAuthority(userId);
        if (marker.isPresent()) {
            return marker.get();
        }
        if (userService == null) {
            return null;
        }
        try {
            User persisted = userService.findUserById(TenantId.SYS_TENANT_ID, id);
            if (persisted != null && persisted.getAuthority() != null) {
                return persisted.getAuthority();
            }
        } catch (RuntimeException e) {
            log.warn("Cluster authority lookup failed for {}: {}", userId, e.getMessage());
        }
        return null;
    }

    public void assertCanReadSimulation(SecurityUser user) {
        Authority live = resolveLiveAuthority(user);
        if (live != Authority.SIMULATION_ENGINEER
                && live != Authority.TENANT_ADMIN
                && live != Authority.SYS_ADMIN) {
            throw CoreSimulationException.forbiddenRole();
        }
    }

    public void assertCanWriteSimulation(SecurityUser user) {
        Authority live = resolveLiveAuthority(user);
        if (live != Authority.SIMULATION_ENGINEER) {
            throw CoreSimulationException.forbiddenRole();
        }
    }
}
