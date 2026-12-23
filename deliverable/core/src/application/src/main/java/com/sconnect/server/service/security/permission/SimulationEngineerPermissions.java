// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.service.security.permission;

import org.springframework.stereotype.Component;
import com.sconnect.server.common.data.TenantEntity;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.EntityId;
import com.sconnect.server.common.data.id.UserId;
import com.sconnect.server.common.data.menu.CustomMenuInfo;
import com.sconnect.server.common.data.permission.Operation;
import com.sconnect.server.common.data.permission.Resource;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.service.security.model.SecurityUser;

/**
 * Minimal permission set for {@link Authority#SIMULATION_ENGINEER}: read/write own profile and
 * settings, read own user, read white-labeling and custom menu of the tenant. Any IoT entity,
 * rule chain, admin setting or write operation outside the simulation domain is denied.
 */
@Component
public class SimulationEngineerPermissions extends AbstractPermissions {

    public SimulationEngineerPermissions() {
        super();
        put(Resource.PROFILE, profilePermissionChecker);
        put(Resource.USER, ownUserPermissionChecker);
        put(Resource.WHITE_LABELING, whiteLabelingReadPermissionChecker);
        put(Resource.CUSTOM_MENU, customMenuReadPermissionChecker);
    }

    private static final PermissionChecker profilePermissionChecker = new PermissionChecker() {

        @Override
        public boolean hasPermission(SecurityUser user, Resource resource, Operation operation) {
            return (operation == Operation.READ || operation == Operation.WRITE)
                    && Authority.SIMULATION_ENGINEER.equals(user.getAuthority());
        }

        @Override
        public boolean hasPermission(SecurityUser user, Operation operation, EntityId entityId, TenantEntity entity) {
            return (operation == Operation.READ || operation == Operation.WRITE)
                    && Authority.SIMULATION_ENGINEER.equals(user.getAuthority())
                    && sameTenant(user, entity);
        }
    };

    private static final PermissionChecker<UserId, User> ownUserPermissionChecker = new PermissionChecker<>() {

        @Override
        public boolean hasPermission(SecurityUser user, Resource resource, Operation operation) {
            return operation == Operation.READ && Authority.SIMULATION_ENGINEER.equals(user.getAuthority());
        }

        @Override
        public boolean hasPermission(SecurityUser user, Operation operation, UserId userId, User entity) {
            return operation == Operation.READ
                    && Authority.SIMULATION_ENGINEER.equals(user.getAuthority())
                    && sameTenant(user, entity)
                    && userId != null
                    && user.getId() != null
                    && user.getId().equals(userId);
        }
    };

    private static final PermissionChecker whiteLabelingReadPermissionChecker = new PermissionChecker() {

        @Override
        public boolean hasPermission(SecurityUser user, Resource resource, Operation operation) {
            return operation == Operation.READ && Authority.SIMULATION_ENGINEER.equals(user.getAuthority());
        }
    };

    private static final PermissionChecker customMenuReadPermissionChecker = new PermissionChecker() {

        @Override
        public boolean hasPermission(SecurityUser user, Resource resource, Operation operation) {
            return operation == Operation.READ && Authority.SIMULATION_ENGINEER.equals(user.getAuthority());
        }

        @Override
        public boolean hasCustomMenuPermission(SecurityUser user, Operation operation, CustomMenuInfo customMenu) {
            return operation == Operation.READ
                    && Authority.SIMULATION_ENGINEER.equals(user.getAuthority())
                    && user.getTenantId() != null
                    && user.getTenantId().equals(customMenu.getTenantId());
        }
    };

    private static boolean sameTenant(SecurityUser user, TenantEntity entity) {
        return user.getTenantId() != null && entity != null && user.getTenantId().equals(entity.getTenantId());
    }
}
