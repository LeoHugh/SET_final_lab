// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.service;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.security.Authority;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Sprint 4 (4.4.5) PBI-21 / AC-21-2: cross-core shared simulation authority/state store backed by the
 * dedicated sim-redis ({@code SC_SIM_REDIS_HOST}/{@code SC_SIM_REDIS_PORT}). Used only as a fast shared
 * marker layer on top of the shared main DB ({@link com.sconnect.server.dao.user.UserService}); when
 * disabled or unreachable callers fall back to DB and fail closed on missing authority.
 */
@ScCoreComponent
@Service
public class SimulationSharedAuthorityStore {

    private static final String AUTHORITY_KEY_PREFIX = "sc:sim:authority:";
    private static final String PRIOR_CUSTOMER_KEY_PREFIX = "sc:sim:prior-customer:";
    private static final int AUTHORITY_TTL_SECONDS = 24 * 3600;
    private static final int PRIOR_CUSTOMER_TTL_SECONDS = 7 * 24 * 3600;
    private static final Logger log = LoggerFactory.getLogger(SimulationSharedAuthorityStore.class);

    private final SimulationSharedRedisClient redis;

    @Autowired
    public SimulationSharedAuthorityStore() {
        this(new SimulationSharedRedisClient());
    }

    public SimulationSharedAuthorityStore(SimulationSharedRedisClient redis) {
        this.redis = redis;
    }

    public boolean isSharedEnabled() {
        return redis != null && redis.isEnabled();
    }

    @PreDestroy
    public void close() {
        if (redis != null) {
            redis.close();
        }
    }

    public void recordAuthority(UUID userId, Authority authority) {
        if (userId == null || authority == null || !isSharedEnabled()) {
            return;
        }
        try {
            redis.set(AUTHORITY_KEY_PREFIX + userId, authority.name(), AUTHORITY_TTL_SECONDS);
        } catch (RuntimeException e) {
            log.warn("Unable to publish simulation authority marker for {}: {}", userId, e.getMessage());
        }
    }

    public Optional<Authority> lookupAuthority(UUID userId) {
        if (userId == null || !isSharedEnabled()) {
            return Optional.empty();
        }
        try {
            String raw = redis.get(AUTHORITY_KEY_PREFIX + userId);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(Authority.valueOf(raw.trim()));
        } catch (RuntimeException e) {
            log.warn("Unable to read simulation authority marker for {}: {}", userId, e.getMessage());
            return Optional.empty();
        }
    }

    public void recordPriorCustomer(UUID userId, CustomerId customerId) {
        if (userId == null || customerId == null || customerId.isNullUid() || !isSharedEnabled()) {
            return;
        }
        try {
            redis.set(PRIOR_CUSTOMER_KEY_PREFIX + userId, customerId.getId().toString(), PRIOR_CUSTOMER_TTL_SECONDS);
        } catch (RuntimeException e) {
            log.warn("Unable to persist prior customer for {}: {}", userId, e.getMessage());
        }
    }

    public Optional<CustomerId> consumePriorCustomer(UUID userId) {
        if (userId == null || !isSharedEnabled()) {
            return Optional.empty();
        }
        try {
            String raw = redis.get(PRIOR_CUSTOMER_KEY_PREFIX + userId);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            CustomerId cid = new CustomerId(UUID.fromString(raw.trim()));
            redis.del(PRIOR_CUSTOMER_KEY_PREFIX + userId);
            return Optional.of(cid);
        } catch (RuntimeException e) {
            log.warn("Unable to consume prior customer for {}: {}", userId, e.getMessage());
            return Optional.empty();
        }
    }
}
