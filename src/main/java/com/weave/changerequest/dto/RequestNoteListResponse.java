package com.weave.changerequest.dto;

import java.util.List;

public record RequestNoteListResponse(
        List<RequestNoteResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {
}