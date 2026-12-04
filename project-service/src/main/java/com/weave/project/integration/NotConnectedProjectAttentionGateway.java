package com.weave.project.integration;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.ProjectHomeAttention;
import com.weave.project.exception.ProjectErrorCode;
import java.util.*;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component @Fallback
public class NotConnectedProjectAttentionGateway implements ProjectAttentionGateway {
    public List<ProjectHomeAttention.Request> read(Collection<UUID> ids, CurrentMember actor) {
        throw new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
    }
}
