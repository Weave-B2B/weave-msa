package com.weave.integration.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Jira ADF(Atlassian Document Format)를 GFM 마크다운으로 바꾼다.
 * 제목·굵게·기울임·취소선·코드·목록·체크리스트·인용·표·링크를 살리고, 마크다운에 없는 밑줄·글자색은 버린다.
 */
public final class AdfText {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
    private static final String ATTACHMENT = "[첨부]";
    /** 문단 안 줄바꿈(hardBreak) 자리. 블록을 쓸 때 들여쓰기에 맞춰 마크다운 줄바꿈으로 바꾼다 */
    private static final char BREAK = ' ';
    /** 줄 앞에서 목록·제목·인용으로 읽힐 표식(- + # > 1. 1)) */
    private static final Pattern LINE_START_MARKER = Pattern.compile("^([ \\t]*)([-+>]|#{1,6}|\\d{1,9}[.)])(?=[ \\t]|$)");
    /** 줄 전체가 구분선·제목 밑줄로 읽힐 표식(--- === ___) */
    private static final Pattern LINE_START_RULE = Pattern.compile("^([ \\t]*)([-=_])(?=\\2{2,}[ \\t]*$)");
    private static final Pattern EDGE_UNDERSCORE = Pattern.compile("(?<![\\p{L}\\p{N}])_|_(?![\\p{L}\\p{N}])");

    private AdfText() {
    }

    public static String toText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText().trim();
        }
        StringBuilder sb = new StringBuilder();
        if (node.isArray() || "doc".equals(node.path("type").asText())) {
            // Jira 화면처럼 최상위 블록 사이에 빈 줄을 둔다
            for (JsonNode child : node.isArray() ? node : node.path("content")) {
                block(child, "", sb);
                sb.append('\n');
            }
        } else {
            block(node, "", sb);
        }
        return sb.toString()
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private static void blocks(JsonNode content, String indent, StringBuilder sb) {
        for (JsonNode child : content) {
            block(child, indent, sb);
        }
    }

    private static void block(JsonNode node, String indent, StringBuilder sb) {
        JsonNode attrs = node.path("attrs");
        switch (node.path("type").asText("")) {
            case "paragraph" -> line(indent, paragraph(node.path("content")), indent, sb);
            case "heading" -> {
                int level = Math.min(6, Math.max(1, attrs.path("level").asInt(1)));
                // 제목 안 줄바꿈은 마크다운 제목을 끊으므로 공백으로 바꾼다
                String text = inline(node.path("content")).replace(BREAK, ' ').strip();
                line(indent, text.isEmpty() ? "" : "#".repeat(level) + " " + text, indent, sb);
            }
            case "bulletList" -> {
                for (JsonNode item : node.path("content")) {
                    listItem(item, indent, "- ", sb);
                }
            }
            case "orderedList" -> {
                int n = attrs.path("order").asInt(1);
                for (JsonNode item : node.path("content")) {
                    listItem(item, indent, (n++) + ". ", sb);
                }
            }
            case "taskList", "decisionList" -> {
                for (JsonNode item : node.path("content")) {
                    String type = item.path("type").asText();
                    if ("taskList".equals(type)) {
                        block(item, indent + "  ", sb);
                        continue;
                    }
                    // 바로 앞 글머리 목록(-)과 한 목록으로 합쳐지지 않도록 *를 쓴다
                    String marker = "taskItem".equals(type)
                            ? ("DONE".equals(item.path("attrs").path("state").asText()) ? "* [x] " : "* [ ] ")
                            : "* ";
                    line(indent + marker, paragraph(item.path("content")), indent + "  ", sb);
                }
            }
            case "listItem" -> listItem(node, indent, "- ", sb);
            case "codeBlock" -> {
                String code = plain(node.path("content"));
                String fence = code.contains("```") ? "~~~~" : "```";
                sb.append(indent).append(fence).append(attrs.path("language").asText("")).append('\n');
                for (String l : code.split("\n", -1)) {
                    sb.append(indent).append(l).append('\n');
                }
                sb.append(indent).append(fence).append('\n');
            }
            case "blockquote", "panel" -> {
                StringBuilder inner = new StringBuilder();
                for (JsonNode child : node.path("content")) {
                    block(child, "", inner);
                    inner.append('\n');
                }
                for (String l : inner.toString().strip().split("\n")) {
                    sb.append(indent).append(l.isEmpty() ? ">" : "> " + l).append('\n');
                }
            }
            case "rule" -> line(indent, "---", indent, sb);
            case "table" -> table(node, indent, sb);
            case "mediaSingle", "mediaGroup", "media" -> line(indent, ATTACHMENT, indent, sb);
            case "blockCard", "embedCard" -> line(indent, attrs.path("url").asText(""), indent, sb);
            case "expand", "nestedExpand" -> {
                String title = attrs.path("title").asText("");
                if (!title.isBlank()) {
                    line(indent, "**" + escape(title) + "**", indent, sb);
                }
                blocks(node.path("content"), indent, sb);
            }
            default -> {
                if (node.has("text") || isInline(node)) {
                    line(indent, inline(node), indent, sb);
                } else {
                    blocks(node.path("content"), indent, sb);
                }
            }
        }
    }

    /** GFM 표. 첫 행 뒤에 구분선을 두고, 셀 안 줄바꿈은 공백으로, |는 \| 로 바꾼다 */
    private static void table(JsonNode node, String indent, StringBuilder sb) {
        boolean header = true;
        for (JsonNode row : node.path("content")) {
            StringBuilder r = new StringBuilder("|");
            int columns = 0;
            for (JsonNode cell : row.path("content")) {
                StringBuilder c = new StringBuilder();
                blocks(cell.path("content"), "", c);
                String text = c.toString().replace("\\\n", " ").strip()
                        .replaceAll("\\s*\\n\\s*", " ").replace("|", "\\|");
                r.append(' ').append(text).append(" |");
                columns += Math.max(1, cell.path("attrs").path("colspan").asInt(1));
            }
            line(indent, r.toString(), indent, sb);
            if (header) {
                line(indent, "|" + " --- |".repeat(Math.max(1, columns)), indent, sb);
                header = false;
            }
        }
    }

    private static void listItem(JsonNode item, String indent, String marker, StringBuilder sb) {
        String childIndent = indent + " ".repeat(marker.length());
        boolean first = true;
        for (JsonNode child : item.path("content")) {
            if (first && "paragraph".equals(child.path("type").asText(""))) {
                line(indent + marker, paragraph(child.path("content")), childIndent, sb);
            } else {
                if (first) {
                    line(indent + marker.stripTrailing(), "", childIndent, sb);
                }
                block(child, childIndent, sb);
            }
            first = false;
        }
        if (first) {
            line(indent + marker.stripTrailing(), "", childIndent, sb);
        }
    }

    private static String inline(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode child : node) {
                sb.append(inline(child));
            }
            return sb.toString();
        }
        JsonNode attrs = node.path("attrs");
        return switch (node.path("type").asText("")) {
            case "text" -> marked(node);
            case "hardBreak" -> String.valueOf(BREAK);
            case "mention" -> {
                String t = attrs.path("text").asText("");
                yield escape(t.isBlank() ? "@" : (t.startsWith("@") ? t : "@" + t));
            }
            case "emoji" -> {
                String t = attrs.path("text").asText("");
                yield t.isBlank() ? attrs.path("shortName").asText("") : t;
            }
            case "status" -> "[" + escape(attrs.path("text").asText("")) + "]";
            case "date" -> date(attrs.path("timestamp").asText(""));
            case "inlineCard" -> attrs.path("url").asText("");
            case "mediaInline" -> ATTACHMENT;
            case "placeholder" -> "";
            default -> inline(node.path("content"));
        };
    }

    /** 문단 글자. 첫 줄과 줄바꿈 뒤 줄이 마크다운 블록(목록·제목 등)으로 읽히지 않게 줄 앞 표식을 이스케이프한다 */
    private static String paragraph(JsonNode content) {
        String[] parts = inline(content).split(String.valueOf(BREAK), -1);
        for (int i = 0; i < parts.length; i++) {
            String part = LINE_START_RULE.matcher(parts[i]).replaceFirst("$1\\\\$2");
            Matcher m = LINE_START_MARKER.matcher(part);
            if (m.find()) {
                // 숫자 목록은 마침표 앞에, 나머지는 표식 앞에 \ 를 넣는다 (1\. / \- / \#)
                String marker = m.group(2);
                int at = m.start(2) + (Character.isDigit(marker.charAt(0)) ? marker.length() - 1 : 0);
                part = part.substring(0, at) + "\\" + part.substring(at);
            }
            parts[i] = part;
        }
        return String.join(String.valueOf(BREAK), parts);
    }

    /** 코드 블록 안처럼 서식·이스케이프 없이 글자만 모은다 */
    private static String plain(JsonNode content) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode child : content) {
            if ("hardBreak".equals(child.path("type").asText())) {
                sb.append('\n');
            } else {
                sb.append(child.path("text").asText(""));
            }
        }
        return sb.toString();
    }

    /** text 노드의 marks(굵게·기울임·취소선·코드·링크)를 마크다운으로 감싼다. 앞뒤 공백은 표식 밖으로 뺀다 */
    private static String marked(JsonNode node) {
        String raw = node.path("text").asText("");
        if (raw.isEmpty()) {
            return "";
        }
        int start = 0;
        int end = raw.length();
        while (start < end && Character.isWhitespace(raw.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(raw.charAt(end - 1))) {
            end--;
        }
        if (start == end) {
            return raw;
        }
        String core = raw.substring(start, end);
        boolean code = false;
        boolean strong = false;
        boolean em = false;
        boolean strike = false;
        String href = null;
        for (JsonNode mark : node.path("marks")) {
            switch (mark.path("type").asText("")) {
                case "code" -> code = true;
                case "strong" -> strong = true;
                case "em" -> em = true;
                case "strike" -> strike = true;
                case "link" -> href = mark.path("attrs").path("href").asText(null);
                default -> {
                    // underline·textColor·subsup 등 마크다운에 없는 서식은 버린다
                }
            }
        }
        String text;
        if (code) {
            String ticks = core.contains("`") ? "``" : "`";
            String pad = core.startsWith("`") || core.endsWith("`") ? " " : "";
            text = ticks + pad + core + pad + ticks;
        } else {
            text = escape(core);
        }
        if (em) {
            text = "*" + text + "*";
        }
        if (strong) {
            text = "**" + text + "**";
        }
        if (strike) {
            text = "~~" + text + "~~";
        }
        if (href != null && !href.isBlank() && !href.equals(core)) {
            text = "[" + text + "](<" + href.replace(">", "%3E") + ">)";
        }
        return raw.substring(0, start) + text + raw.substring(end);
    }

    /** 원문 글자가 마크다운 서식으로 읽히지 않게 한다. 단어 안 밑줄(max_attempts)은 그대로 둔다 */
    private static String escape(String text) {
        String s = text.replace("\\", "\\\\")
                .replace("*", "\\*")
                .replace("`", "\\`")
                .replace("<", "\\<")
                .replace("~~", "\\~\\~");
        return EDGE_UNDERSCORE.matcher(s).replaceAll("\\\\_");
    }

    private static String date(String timestamp) {
        try {
            return DATE.format(Instant.ofEpochMilli(Long.parseLong(timestamp)));
        } catch (NumberFormatException e) {
            return timestamp;
        }
    }

    private static boolean isInline(JsonNode node) {
        return switch (node.path("type").asText("")) {
            case "hardBreak", "mention", "emoji", "status", "date", "inlineCard", "mediaInline" -> true;
            default -> false;
        };
    }

    /** 한 블록을 쓴다. 문단 안 줄바꿈은 마크다운 줄바꿈(\ + 개행)으로 바꾸고 다음 줄을 continuation만큼 들여쓴다 */
    private static void line(String prefix, String text, String continuation, StringBuilder sb) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == BREAK) {
            end--;
        }
        sb.append(prefix).append(text.substring(0, end).replace(String.valueOf(BREAK), "\\\n" + continuation)).append('\n');
    }
}
