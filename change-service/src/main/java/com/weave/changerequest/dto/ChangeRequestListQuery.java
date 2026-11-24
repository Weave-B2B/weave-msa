package com.weave.changerequest.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ChangeRequestListQuery(

        @Size(max = 500)
        String keyword,

        @Size(max = 30)
        String progressStatus,

        @Size(max = 30)
        String priority,

        UUID assigneeMemberId,

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        OffsetDateTime createdFrom,

        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
        OffsetDateTime createdTo,

        @Min(0)
        Integer page,

        @Min(1)
        @Max(100)
        Integer size
) {

    public ChangeRequestListQuery {
        page = page == null ? 0 : page;
        size = size == null ? 20 : size;
    }
}