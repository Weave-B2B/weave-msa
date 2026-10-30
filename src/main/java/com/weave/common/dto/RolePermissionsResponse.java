package com.weave.common.dto;

import java.util.List;

public record RolePermissionsResponse(String role, List<String> permissions, boolean policyProvisional) { }
