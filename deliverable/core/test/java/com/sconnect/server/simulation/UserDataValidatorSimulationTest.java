// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.sconnect.server.common.data.Customer;
import com.sconnect.server.common.data.User;
import com.sconnect.server.common.data.id.CustomerId;
import com.sconnect.server.common.data.id.TenantId;
import com.sconnect.server.common.data.security.Authority;
import com.sconnect.server.dao.customer.CustomerDao;
import com.sconnect.server.dao.service.validator.UserDataValidator;
import com.sconnect.server.dao.tenant.TenantService;
import com.sconnect.server.dao.usagerecord.ApiLimitService;
import com.sconnect.server.dao.user.UserDao;
import com.sconnect.server.dao.user.UserService;
import com.sconnect.server.exception.DataValidationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserDataValidatorSimulationTest {

    private static final TenantId TENANT_ID = TenantId.fromUUID(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final CustomerId CUSTOMER_ID = new CustomerId(UUID.fromString("22222222-2222-2222-2222-222222222222"));

    private UserDataValidator validator;
    private TenantService tenantService;

    @BeforeEach
    void setUp() {
        validator = new UserDataValidator();
        tenantService = mock(TenantService.class);
        ApiLimitService apiLimitService = mock(ApiLimitService.class);
        when(apiLimitService.checkEntitiesLimit(any(), any())).thenReturn(true);
        when(tenantService.tenantExists(any())).thenReturn(true);

        CustomerDao customerDao = mock(CustomerDao.class);
        Customer customer = new Customer(CUSTOMER_ID);
        customer.setTenantId(TENANT_ID);
        when(customerDao.findById(TENANT_ID, CUSTOMER_ID.getId())).thenReturn(customer);
        ReflectionTestUtils.setField(validator, "tenantService", tenantService);
        ReflectionTestUtils.setField(validator, "customerDao", customerDao);
        ReflectionTestUtils.setField(validator, "userDao", mock(UserDao.class));
        ReflectionTestUtils.setField(validator, "userService", mock(UserService.class));
        ReflectionTestUtils.setField(validator, "apiLimitService", apiLimitService);
    }

    private User engineer(TenantId tenantId, CustomerId customerId) {
        User user = new User();
        user.setEmail("sim@sconnect.org");
        user.setAuthority(Authority.SIMULATION_ENGINEER);
        user.setTenantId(tenantId);
        user.setCustomerId(customerId);
        return user;
    }

    @Test
    void acceptsEngineerBoundToExistingTenantWithoutCustomer() {
        User user = engineer(TENANT_ID, null);
        User old = validator.validate(user, User::getTenantId);
        assertThat(old).isNull();
        // Validator normalizes absent customer to NULL_UUID (tenant-level user, not customer-bound).
        assertThat(user.getTenantId()).isEqualTo(TENANT_ID);
        assertThat(user.getCustomerId().isNullUid()).isTrue();
    }

    @Test
    void rejectsEngineerWithoutTenant() {
        User user = engineer(TenantId.SYS_TENANT_ID, null);
        assertThatThrownBy(() -> validator.validate(user, User::getTenantId))
                .isInstanceOf(DataValidationException.class)
                .hasMessageContaining("Simulation engineer should be assigned to tenant!");
    }

    @Test
    void rejectsEngineerWithNullTenant() {
        User user = engineer(null, null);
        assertThatThrownBy(() -> validator.validate(user, User::getTenantId))
                .isInstanceOf(DataValidationException.class)
                .hasMessageContaining("Simulation engineer should be assigned to tenant!");
    }

    @Test
    void rejectsEngineerAssignedToCustomer() {
        User user = engineer(TENANT_ID, CUSTOMER_ID);
        assertThatThrownBy(() -> validator.validate(user, User::getTenantId))
                .isInstanceOf(DataValidationException.class)
                .hasMessageContaining("Simulation engineer can't be assigned to customer!");
    }

    @Test
    void rejectsEngineerForNonExistentTenant() {
        when(tenantService.tenantExists(TENANT_ID)).thenReturn(false);
        User user = engineer(TENANT_ID, null);
        assertThatThrownBy(() -> validator.validate(user, User::getTenantId))
                .isInstanceOf(DataValidationException.class)
                .hasMessageContaining("non-existent tenant");
    }

    @Test
    void existingAuthoritiesKeepOriginalRules() {
        User tenantAdmin = new User();
        tenantAdmin.setEmail("tenant@sconnect.org");
        tenantAdmin.setAuthority(Authority.TENANT_ADMIN);
        tenantAdmin.setTenantId(TENANT_ID);
        assertThat(validator.validate(tenantAdmin, User::getTenantId)).isNull();

        User sysAdmin = new User();
        sysAdmin.setEmail("sysadmin@sconnect.org");
        sysAdmin.setAuthority(Authority.SYS_ADMIN);
        sysAdmin.setTenantId(TenantId.SYS_TENANT_ID);
        assertThat(validator.validate(sysAdmin, User::getTenantId)).isNull();

        User customerUser = new User();
        customerUser.setEmail("customer@sconnect.org");
        customerUser.setAuthority(Authority.CUSTOMER_USER);
        customerUser.setTenantId(TENANT_ID);
        customerUser.setCustomerId(CUSTOMER_ID);
        assertThat(validator.validate(customerUser, User::getTenantId)).isNull();
    }
}
