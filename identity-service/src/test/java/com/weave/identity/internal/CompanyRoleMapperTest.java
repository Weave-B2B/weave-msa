package com.weave.identity.internal;

import static org.junit.jupiter.api.Assertions.*;
import com.weave.global.auth.CompanyRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CompanyRoleMapperTest {
    @Test
    @DisplayName("모놀리스와 같은 역할 변환 규칙을 적용한다")
    void mapsRolesLikeMonolith() {
        assertEquals(CompanyRole.ADMIN, CompanyRoleMapper.map("OWNER"));
        assertEquals(CompanyRole.ADMIN, CompanyRoleMapper.map("admin"));
        assertEquals(CompanyRole.ADMIN, CompanyRoleMapper.map(" COMPANY_ADMIN "));
        assertEquals(CompanyRole.PM, CompanyRoleMapper.map("PM"));
        assertEquals(CompanyRole.PM, CompanyRoleMapper.map("PROJECT_MANAGER"));
        assertEquals(CompanyRole.MEMBER, CompanyRoleMapper.map("APPROVER"));
        assertEquals(CompanyRole.MEMBER, CompanyRoleMapper.map("MEMBER"));
        assertNull(CompanyRoleMapper.map(""));
        assertNull(CompanyRoleMapper.map("  "));
        assertNull(CompanyRoleMapper.map(null));
    }
}
