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
    void 헤더와_본문을_꺼내고_발신자는_소문자_주소로() {
        MessagePart payload = new MessagePart().setMimeType("multipart/alternative")
                .setParts(List.of(part("text/plain", "카드 결제를 추가해 주세요."), part("text/html", "<p>카드 결제를 추가해 주세요.</p>")));

        ParsedMail mail = parser.parse(message(payload));

        assertThat(mail.fromEmail()).isEqualTo("client@example.com");
        assertThat(mail.subject()).isEqualTo("결제 기능 추가 요청");
        assertThat(mail.threadId()).isEqualTo("t1");
        assertThat(mail.bodyText()).isEqualTo("카드 결제를 추가해 주세요.");
    }

    @Test
    void html을_우선해_text_plain의_강제_줄바꿈을_피한다() {
        MessagePart payload = new MessagePart().setMimeType("multipart/alternative")
                .setParts(List.of(part("text/plain", "결제 화면에서 카드사 선택 후\r\n할부 개월 수도 고를 수 있게 해 주세요.\r\n감사합니다."),
                        part("text/html", "<div dir=\"ltr\"><div>결제 화면에서 카드사 선택 후 할부 개월 수도 고를 수 있게 해 주세요.</div>\r\n<div>감사합니다.</div></div>")));

        assertThat(parser.parse(message(payload)).bodyText())
                .isEqualTo("결제 화면에서 카드사 선택 후 할부 개월 수도 고를 수 있게 해 주세요.\n감사합니다.");
    }

    @Test
    void 줄바꿈이_보이는_html은_소스의_줄바꿈을_살린다() {
        String html = "<div dir=\"ltr\"><span style=\"font-size:16px;white-space:break-spaces\">안녕하세요, 담당자님\r\n요청사항 전달드립니다.\r\n\r\n첫째, 검색 필터 유지.\u2028둘째, 영문 페이지 검토.</span></div>\r\n";

        assertThat(MailMessageParser.htmlToText(html))
                .isEqualTo("안녕하세요, 담당자님\n요청사항 전달드립니다.\n\n첫째, 검색 필터 유지.\n둘째, 영문 페이지 검토.");
    }

    @Test
    void html이_비어_있으면_text_plain을_쓴다() {
        MessagePart payload = new MessagePart().setMimeType("multipart/alternative")
                .setParts(List.of(part("text/plain", "엑셀 다운로드 추가 요청"), part("text/html", "<div><br></div>")));

        assertThat(parser.parse(message(payload)).bodyText()).isEqualTo("엑셀 다운로드 추가 요청");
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

    @Test
    void 첨부파일은_본문에서_빼고_목록으로_꺼내며_본문_삽입_이미지는_뺀다() {
        MessagePart file = new MessagePart().setMimeType("message/rfc822").setFilename("고객요청_1028.eml")
                .setBody(new MessagePartBody().setAttachmentId("a1").setSize(126_976));
        MessagePart small = new MessagePart().setMimeType("text/plain").setFilename("메모.txt")
                .setBody(new MessagePartBody().setData("aGk").setSize(2));
        MessagePart logo = new MessagePart().setMimeType("image/png").setFilename("logo.png")
                .setHeaders(List.of(new MessagePartHeader().setName("Content-ID").setValue("<logo>"),
                        new MessagePartHeader().setName("Content-Disposition").setValue("inline; filename=logo.png")))
                .setBody(new MessagePartBody().setAttachmentId("a2").setSize(10));
        MessagePart payload = new MessagePart().setMimeType("multipart/mixed")
                .setParts(List.of(part("text/plain", "첨부 확인 부탁드립니다."), file, small, logo));

        ParsedMail mail = parser.parse(message(payload));

        assertThat(mail.bodyText()).isEqualTo("첨부 확인 부탁드립니다.");
        assertThat(mail.attachments()).extracting(ParsedMail.Attachment::filename)
                .containsExactly("고객요청_1028.eml", "메모.txt");
        assertThat(mail.attachments().get(0).attachmentId()).isEqualTo("a1");
        assertThat(mail.attachments().get(0).size()).isEqualTo(126_976);
        assertThat(mail.attachments().get(1).data()).isEqualTo("aGk");
    }

    @Test
    void 자동_발송_대량_메일과_noreply_발신자를_판정한다() {
        assertThat(MailMessageParser.isAutomated(List.of(h("Auto-Submitted", "auto-replied")), "a@b.com")).isTrue();
        assertThat(MailMessageParser.isAutomated(List.of(h("Auto-Submitted", "no")), "a@b.com")).isFalse();
        assertThat(MailMessageParser.isAutomated(List.of(h("List-Unsubscribe", "<mailto:x@y>")), "a@b.com")).isTrue();
        assertThat(MailMessageParser.isAutomated(List.of(h("Precedence", "Bulk")), "a@b.com")).isTrue();
        assertThat(MailMessageParser.isAutomated(List.of(), "no-reply@b.com")).isTrue();
        assertThat(MailMessageParser.isAutomated(List.of(), "noreplyteam@b.com")).isFalse();
        assertThat(MailMessageParser.isAutomated(List.of(), "client@b.com")).isFalse();
    }

    private static MessagePartHeader h(String name, String value) {
        return new MessagePartHeader().setName(name).setValue(value);
    }
}
