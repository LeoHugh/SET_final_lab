// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.service.install.lts;

import org.springframework.stereotype.Component;
import com.sconnect.server.queue.util.ScCoreComponent;

/**
 * Registration-only migration that makes {@link MigrationService} discover version {@code 4.4.2.0} and execute
 * {@code data/upgrade/lts/4.4.2.0/schema_update.sql}. The schema update is idempotent and creates the three
 * PBI-01 simulation tables ({@code simulation_model}, {@code simulation_task}, {@code simulation_outbox}).
 */
@Component
@ScCoreComponent
public class V4_4_2_0Migration implements Migration {

    @Override
    public String getVersion() {
        return "4.4.2.0";
    }
}
