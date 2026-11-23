package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartBody;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.weave.mail.dto.ParsedMail;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class MailMessageParserTest {

    private final MailMessageParser parser = new MailMessageParser();

    private static MessagePart part(String mime, String text) {
        return new MessagePart().setMimeType(mime).setBody(new MessagePartBody()
                .setData(Base64.getUrlEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8))));
    }

    private static Message message(MessagePart payload) {
        payload.setHeaders(List.of(
                new MessagePartHeader().setName("From").setValue("홍길동 <Client@Example.COM>"),
                new MessagePartHeader().setName("To").setValue("pm@weave.io"),
                new MessagePartHeader().setName("Subject").setValue("결제 기능 추가 요청")));
        return new Message().setId("m1").setThreadId("t1").setInternalDate(1_763_000_000_000L).setPayload(payload);
    }

    @Test
    void 헤더와_text_plain_본문을_꺼내고_발신자는_소문자_주소로() {
        MessagePart payload = new MessagePart().setMimeType("multipart/alternative")
                .setParts(List.of(part("text/plain", "카드 결제를 추가해 주세요."), part("text/html", "<p>무시</p>")));

        ParsedMail mail = parser.parse(message(payload));

        assertThat(mail.fromEmail()).isEqualTo("client@example.com");
        assertThat(mail.subject()).isEqualTo("결제 기능 추가 요청");
        assertThat(mail.threadId()).isEqualTo("t1");
        assertThat(mail.bodyText()).isEqualTo("카드 결제를 추가해 주세요.");
    }

    @Test
    void text_plain이_없으면_html을_텍스트로_바꾸고_인용은_뺀다() {
        MessagePart payload = part("text/html",
                "<div>환불 기능도 필요합니다.<br>감사합니다.</div><blockquote>이전 메일</blockquote>");

        assertThat(parser.parse(message(payload)).bodyText()).isEqualTo("환불 기능도 필요합니다.\n감사합니다.");
    }

    @Test
    void 회신의_이전_메일_인용을_잘라낸다() {
        String body = """
                네, 엑셀 다운로드도 추가해 주세요.

                2026년 11월 20일 (목) 오후 3:00, PM <pm@weave.io>님이 작성:
                > 결제 기능 일정 공유드립니다.
                """;
        assertThat(MailMessageParser.stripQuoted(body)).isEqualTo("네, 엑셀 다운로드도 추가해 주세요.");
        assertThat(MailMessageParser.stripQuoted("요청입니다.\nOn Thu, Nov 20 wrote:\n> old"))
                .isEqualTo("요청입니다.");
    }
}
