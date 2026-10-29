package com.weave.changerequest.dto;

import java.util.UUID;

public record ReviewContext(UUID reviewVersionId, UUID projectId, UUID baselineId) {
}
