// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import com.sconnect.server.controller.AuthController;
import com.sconnect.server.controller.CustomMenuController;
import com.sconnect.server.controller.UserController;
import com.sconnect.server.controller.WhiteLabelingController;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class SimulationAccessAnnotationsTest {

    private static String preAuthorize(Class<?> type, String methodName, Class<?>... parameterTypes) throws Exception {
        Method method = type.getDeclaredMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertThat(annotation).as("@PreAuthorize on %s.%s", type.getSimpleName(), methodName).isNotNull();
        return annotation.value();
    }

    @Test
    void engineerCanAccessLoginStateSettingsWhiteLabelAndMenuReadEndpoints() throws Exception {
        assertThat(preAuthorize(AuthController.class, "getUser")).contains("SIMULATION_ENGINEER");
        assertThat(preAuthorize(UserController.class, "getUserById", String.class)).contains("SIMULATION_ENGINEER");
        assertThat(preAuthorize(UserController.class, "getUserSettings")).contains("SIMULATION_ENGINEER");
        assertThat(preAuthorize(UserController.class, "getGeneralUserSettings")).contains("SIMULATION_ENGINEER");
        assertThat(preAuthorize(WhiteLabelingController.class, "getWhiteLabelParams")).contains("SIMULATION_ENGINEER");
        assertThat(preAuthorize(CustomMenuController.class, "getCustomMenu",
                String.class, jakarta.servlet.http.HttpServletResponse.class)).contains("SIMULATION_ENGINEER");
    }

    @Test
    void engineerIsNotGrantedAdminWriteEndpoints() throws Exception {
        assertThat(preAuthorize(UserController.class, "saveUser",
                com.sconnect.server.common.data.User.class, boolean.class, String.class,
                String[].class, jakarta.servlet.http.HttpServletRequest.class))
                .doesNotContain("SIMULATION_ENGINEER");
        assertThat(preAuthorize(WhiteLabelingController.class, "saveWhiteLabelParams",
                com.sconnect.server.common.data.wl.WhiteLabelingParams.class, String.class))
                .doesNotContain("SIMULATION_ENGINEER");
        assertThat(preAuthorize(CustomMenuController.class, "createCustomMenu",
                String[].class, boolean.class, com.sconnect.server.common.data.menu.CustomMenuInfo.class))
                .doesNotContain("SIMULATION_ENGINEER");
    }
}
