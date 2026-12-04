package com.weave.mail.integration;

import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedMailAttachmentStore implements MailAttachmentStore {
    @Override
    public UUID store(UUID projectId, UUID createdBy, String filename, String mimeType, byte[] content) {
        throw new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE);
    }
}
