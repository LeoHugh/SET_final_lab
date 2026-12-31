// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.service.security.auth;

import com.sconnect.server.cache.ScCacheValueWrapper;
import com.sconnect.server.cache.ScTransactionalCache;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.service.security.model.token.JwtTokenFactory;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Sprint 4 (4.4.5) AC-21-1 boundary tests for {@link DefaultTokenOutdatingService}: logout timestamps
 * resolved by sessionId use inclusive (<=) second comparison, while userId global credential
 * invalidation keeps strict (<) comparison.
 */
class ClusterLogoutBoundaryTest {

    private static final String TOKEN = "token";
    private static final long BASE_SECOND_MS = 1_700_000_000_000L;

    private ScTransactionalCache<String, Long> cache;
    private JwtTokenFactory tokenFactory;
    private DefaultTokenOutdatingService service;
    private UserId userId;
    private String sessionId;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        cache = mock(ScTransactionalCache.class);
        tokenFactory = mock(JwtTokenFactory.class);
        service = new DefaultTokenOutdatingService(cache, tokenFactory);
        userId = new UserId(UUID.randomUUID());
        sessionId = UUID.randomUUID().toString();
    }

    private void givenTokenIssuedAt(long issueTimeMs, String tokenSessionId) {
        Claims claims = Jwts.claims()
                .issuedAt(new Date(issueTimeMs))
                .add("sessionId", tokenSessionId)
                .build();
        @SuppressWarnings("unchecked")
        Jws<Claims> jws = mock(Jws.class);
        when(jws.getPayload()).thenReturn(claims);
        when(tokenFactory.parseTokenClaims(TOKEN)).thenReturn(jws);
    }

    private void givenCacheEntry(String key, long outdatedTimeMs) {
        @SuppressWarnings("unchecked")
        ScCacheValueWrapper<Long> wrapper = mock(ScCacheValueWrapper.class);
        when(wrapper.get()).thenReturn(outdatedTimeMs);
        when(cache.get(key)).thenReturn(wrapper);
    }

    @Test
    void sessionLogoutInSameSecondOutdatesOldToken() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(sessionId, BASE_SECOND_MS + 900L);

        assertThat(service.isOutdated(TOKEN, userId)).isTrue();
    }

    @Test
    void sessionLogoutInPreviousSecondDoesNotOutdateToken() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(sessionId, BASE_SECOND_MS - 1L);

        assertThat(service.isOutdated(TOKEN, userId)).isFalse();
    }

    @Test
    void sessionLogoutInNextSecondOutdatesToken() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(sessionId, BASE_SECOND_MS + 1_000L);

        assertThat(service.isOutdated(TOKEN, userId)).isTrue();
    }

    @Test
    void userIdInvalidationInSameSecondKeepsStrictComparison() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(userId.toString(), BASE_SECOND_MS + 900L);

        assertThat(service.isOutdated(TOKEN, userId)).isFalse();
    }

    @Test
    void userIdInvalidationInNextSecondStillOutdatesToken() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(userId.toString(), BASE_SECOND_MS + 1_000L);

        assertThat(service.isOutdated(TOKEN, userId)).isTrue();
    }

    @Test
    void userIdInvalidationInPreviousSecondDoesNotOutdateToken() {
        long issueTime = BASE_SECOND_MS + 250L;
        givenTokenIssuedAt(issueTime, sessionId);
        givenCacheEntry(userId.toString(), BASE_SECOND_MS - 1L);

        assertThat(service.isOutdated(TOKEN, userId)).isFalse();
    }
}
