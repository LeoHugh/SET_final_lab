// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import org.junit.jupiter.api.Test;
import com.sconnect.server.common.data.permission.Resource;
import com.sconnect.server.common.data.security.Authority;

import java.util.Arrays;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthoritySimulationTest {

    @Test
    void simulationEngineerIsDedicatedConstantWithStableCode() {
        assertThat(Authority.SIMULATION_ENGINEER.name()).isEqualTo("SIMULATION_ENGINEER");
        assertThat(Authority.SIMULATION_ENGINEER.getCode()).isEqualTo(3);
        assertThat(Authority.SIMULATION_ENGINEER.getCode()).isNotEqualTo(Authority.CUSTOMER_USER.getCode());
        assertThat(Authority.SIMULATION_ENGINEER).isNotEqualTo(Authority.CUSTOMER_USER);
    }

    @Test
    void parseIsCaseInsensitiveAndExistingCodesUnchanged() {
        assertThat(Authority.parse("SIMULATION_ENGINEER")).isEqualTo(Authority.SIMULATION_ENGINEER);
        assertThat(Authority.parse("simulation_engineer")).isEqualTo(Authority.SIMULATION_ENGINEER);
        assertThat(Authority.parse(null)).isNull();
        assertThat(Authority.parse("")).isNull();
        assertThat(Authority.parse("UNKNOWN_ROLE")).isNull();

        assertThat(Authority.SYS_ADMIN.getCode()).isZero();
        assertThat(Authority.TENANT_ADMIN.getCode()).isEqualTo(1);
        assertThat(Authority.CUSTOMER_USER.getCode()).isEqualTo(2);
    }

    @Test
    void enumContainsExactlyOneSimulationRoleVariant() {
        long simulationRoles = Arrays.stream(Authority.values())
                .filter(authority -> authority.name().contains("SIMULATION"))
                .count();
        assertThat(simulationRoles).isEqualTo(1);
    }

    @Test
    void simulationEngineerHasMinimalResourceSet() {
        Set<Resource> resources = Resource.resourcesByAuthority.get(Authority.SIMULATION_ENGINEER);
        assertThat(resources).containsExactlyInAnyOrder(
                Resource.PROFILE,
                Resource.USER,
                Resource.WHITE_LABELING,
                Resource.CUSTOM_MENU
        );
        assertThat(resources).doesNotContain(
                Resource.DEVICE,
                Resource.RULE_CHAIN,
                Resource.ADMIN_SETTINGS,
                Resource.TENANT,
                Resource.ALARM
        );
    }
}
