// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.service.security.model.SecurityUser;
import com.sconnect.server.simulation.model.CoreSimulationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces real-time role revocation and grant visibility on {@code /api/simulation/**} (PBI-13 / AC-13-3).
 * Whenever a user's {@code SIMULATION_ENGINEER} role is revoked via governance, already-issued JWTs are
 * rejected immediately with {@code 403 SIM-403-001} on the very next request without waiting for token expiry.
 */
@Service
public class SimulationLiveRoleService {

    private final UserService userService;
    private final Map<UUID, Authority> liveOverrides = new ConcurrentHashMap<>();

    @Autowired
    public SimulationLiveRoleService(UserService userService) {
        this.userService = userService;
    }

    /**
     * Records an immediate in-memory authority transition alongside DB persistence so revocation is
     * observable instantaneously even if downstream caches are warming.
     */
    public void recordAuthorityChange(UUID userId, Authority newAuthority) {
        if (userId != null && newAuthority != null) {
            liveOverrides.put(userId, newAuthority);
        }
    }

    public Authority resolveLiveAuthority(SecurityUser user) {
        if (user == null) {
            return null;
        }
        UserId id = user.getId();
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
