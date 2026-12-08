package com.weave.mail.service;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.weave.mail.dto.ParsedMail;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Gmail 메시지(format=full) → 수집용 값. text/html을 텍스트로 바꿔 우선 쓰고 없으면 text/plain을 쓴다
 * — Gmail의 text/plain은 76자 안팎에서 강제 줄바꿈돼 있어, 작성자가 넣은 줄바꿈만 남기려고 html을 먼저 본다.
 * 회신에 딸려 오는 이전 메일 인용(> 줄, "...wrote:", "-----Original Message-----" 이후)은 잘라낸다
 * — 이전 메일은 같은 CR의 앞선 원문으로 이미 저장돼 있어, 남기면 Agent 1이 같은 항목을 다시 뽑는다.
 */
@Component
public class MailMessageParser {

    private static final List<Pattern> QUOTE_STARTS = List.of(
            Pattern.compile("^On .+ wrote:\\s*$"),
            Pattern.compile("^\\d{4}년 .+ 작성:\\s*$"),
            Pattern.compile("^-{2,}\\s*Original Message\\s*-{2,}\\s*$", Pattern.CASE_INSENSITIVE),
            Pattern.compile("^-{2,}\\s*원본 메시지\\s*-{2,}\\s*$"),
            Pattern.compile("^From: .+$"));

    /** 소스의 줄바꿈을 그대로 화면에 보이게 하는 html (붙여 넣은 글 등: white-space:pre*·break-spaces, <pre>) */
    private static final Pattern PREFORMATTED =
            Pattern.compile("(?i)white-space\\s*:\\s*(pre|pre-wrap|pre-line|break-spaces)\\b|<pre[\\s>]");

    private static final Pattern NO_REPLY = Pattern.compile("^(no-?reply|do-?not-?reply|mailer-daemon|postmaster)[@+.]");

    public ParsedMail parse(Message message) {
        MessagePart payload = message.getPayload();
        List<MessagePartHeader> headers = payload == null || payload.getHeaders() == null ? List.of() : payload.getHeaders();
        String from = header(headers, "From");
        String body = extractBody(payload);
        OffsetDateTime receivedAt = message.getInternalDate() == null
                ? OffsetDateTime.now(ZoneOffset.UTC)
                : Instant.ofEpochMilli(message.getInternalDate()).atOffset(ZoneOffset.UTC);
        return new ParsedMail(message.getId(), message.getThreadId(), emailOf(from), from, header(headers, "To"),
                header(headers, "Subject"), receivedAt, stripQuoted(body), attachments(payload),
                isAutomated(headers, emailOf(from)));
    }

    /** 자동 발송·대량 메일 (RFC 3834 Auto-Submitted, 메일링 리스트·대량 발송 헤더, noreply 발신자) */
    static boolean isAutomated(List<MessagePartHeader> headers, String fromEmail) {
        String autoSubmitted = header(headers, "Auto-Submitted");
        if (autoSubmitted != null && !"no".equalsIgnoreCase(autoSubmitted.strip())) {
            return true;
        }
        if (header(headers, "List-Unsubscribe") != null || header(headers, "List-Id") != null) {
            return true;
        }
        String precedence = header(headers, "Precedence");
        if (precedence != null && Set.of("bulk", "list", "junk").contains(precedence.strip().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return fromEmail != null && NO_REPLY.matcher(fromEmail).find();
    }

    static String emailOf(String fromHeader) {
        if (fromHeader == null || fromHeader.isBlank()) {
            return null;
        }
        try {
            InternetAddress[] parsed = InternetAddress.parseHeader(fromHeader, false);
            return parsed.length == 0 ? null : parsed[0].getAddress().trim().toLowerCase(Locale.ROOT);
        } catch (AddressException e) {
            return null;
        }
    }

    static String stripQuoted(String body) {
        if (body == null) {
            return "";
        }
        StringBuilder kept = new StringBuilder();
        for (String line : body.replace("\r\n", "\n").split("\n", -1)) {
            String trimmed = line.strip();
            if (QUOTE_STARTS.stream().anyMatch(p -> p.matcher(trimmed).matches())) {
                break;
            }
            if (trimmed.startsWith(">")) {
                continue;
            }
            kept.append(line).append('\n');
        }
        return kept.toString().strip();
    }

    private static String extractBody(MessagePart part) {
        String html = find(part, "text/html");
        String text = html == null ? "" : htmlToText(html);
        if (!text.isBlank()) {
            return text;
        }
        String plain = find(part, "text/plain");
        return plain == null ? "" : plain;
    }

    private static String find(MessagePart part, String mimeType) {
        if (part == null) {
            return null;
        }
        if (part.getFilename() != null && !part.getFilename().isBlank()) {
            return null;                                    // 첨부파일은 본문이 아니다
        }
        if (mimeType.equalsIgnoreCase(part.getMimeType()) && part.getBody() != null && part.getBody().getData() != null) {
            return new String(Base64.getUrlDecoder().decode(part.getBody().getData()), StandardCharsets.UTF_8);
        }
        if (part.getParts() != null) {
            for (MessagePart child : part.getParts()) {
                String found = find(child, mimeType);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** 파일 이름이 있는 파트. 본문에 끼워 넣은 이미지(inline + Content-ID, 서명 이미지 등)는 뺀다 */
    static List<ParsedMail.Attachment> attachments(MessagePart payload) {
        List<ParsedMail.Attachment> found = new ArrayList<>();
        collect(payload, found);
        return found;
    }

    private static void collect(MessagePart part, List<ParsedMail.Attachment> found) {
        if (part == null) {
            return;
        }
        if (part.getFilename() != null && !part.getFilename().isBlank() && part.getBody() != null && !embedded(part)) {
            Integer size = part.getBody().getSize();
            found.add(new ParsedMail.Attachment(part.getFilename().strip(), part.getMimeType(),
                    part.getBody().getAttachmentId(), part.getBody().getData(), size == null ? 0 : size));
        }
        if (part.getParts() != null) {
            part.getParts().forEach(child -> collect(child, found));
        }
    }

    private static boolean embedded(MessagePart part) {
        List<MessagePartHeader> headers = part.getHeaders() == null ? List.of() : part.getHeaders();
        String disposition = header(headers, "Content-Disposition");
        return header(headers, "Content-ID") != null
                && (disposition == null || disposition.strip().toLowerCase(Locale.ROOT).startsWith("inline"));
    }

    static String htmlToText(String html) {
        boolean preformatted = PREFORMATTED.matcher(html).find();
        String text = html
                .replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", "")
                .replaceAll("(?is)<blockquote[^>]*>.*?</blockquote>", "")   // 인용된 이전 메일
                .replaceAll("\\r\\n?|[\\u2028\\u2029]", "\n")             // CRLF·유니코드 줄 구분자 → \n
                // 보통 html에서 소스의 줄바꿈·들여쓰기는 화면에 안 보이는 공백. 줄바꿈이 보이는 html이면 줄바꿈은 남긴다
                .replaceAll(preformatted ? "[ \\t\\x0B\\f]+" : "\\s+", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|li|tr|h[1-6])>", "\n")
                .replaceAll("(?s)<[^>]+>", "");
        return text.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("[ \\t]*\n[ \\t]*", "\n").replaceAll("\n{3,}", "\n\n").strip();
    }

    private static String header(List<MessagePartHeader> headers, String name) {
        return headers.stream().filter(h -> name.equalsIgnoreCase(h.getName()))
                .map(MessagePartHeader::getValue).findFirst().orElse(null);
    }
}
