package com.weave.mail.dispatch;

import java.util.UUID;

/** 같은 Gmail을 다시 연결함 (#115). 커밋 후 끊겨 있던 기간(sinceDays)의 메일을 보완 수집한다 */
public record MailReconnectedEvent(UUID mailConnectionId, int sinceDays) {
}
