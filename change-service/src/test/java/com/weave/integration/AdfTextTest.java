package com.weave.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.integration.client.AdfText;
import org.junit.jupiter.api.Test;

class AdfTextTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private String render(String json) throws Exception {
        return AdfText.toText(mapper.readTree(json));
    }

    @Test
    void rendersHeadingsMarksHardBreaksAndInlineNodesAsMarkdown() throws Exception {
        String doc = """
                {"type":"doc","version":1,"content":[
                  {"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"배경"}]},
                  {"type":"paragraph","content":[
                    {"type":"text","text":"굵게 ","marks":[{"type":"strong"}]},
                    {"type":"text","text":"기울임","marks":[{"type":"em"}]},{"type":"text","text":" "},
                    {"type":"text","text":"취소","marks":[{"type":"strike"}]},{"type":"text","text":" "},
                    {"type":"text","text":"max_attempts=1","marks":[{"type":"code"}]},
                    {"type":"text","text":" 밑줄","marks":[{"type":"underline"}]},
                    {"type":"hardBreak"},
                    {"type":"mention","attrs":{"id":"1","text":"@홍길동"}},{"type":"text","text":" "},
                    {"type":"emoji","attrs":{"shortName":":smile:","text":"😄"}},{"type":"text","text":" "},
                    {"type":"status","attrs":{"text":"진행 중"}},{"type":"text","text":" 마감 "},
                    {"type":"date","attrs":{"timestamp":"1767225600000"}},{"type":"hardBreak"}
                  ]},
                  {"type":"paragraph","content":[
                    {"type":"text","text":"문서","marks":[{"type":"link","attrs":{"href":"https://example.com/a"}}]},
                    {"type":"text","text":" "},{"type":"inlineCard","attrs":{"url":"https://example.atlassian.net/browse/A-1"}}
                  ]}
                ]}""";

        assertThat(render(doc)).isEqualTo("""
                ## 배경

                **굵게** *기울임* ~~취소~~ `max_attempts=1` 밑줄\\
                @홍길동 😄 [진행 중] 마감 2026-01-01

                [문서](<https://example.com/a>) https://example.atlassian.net/browse/A-1""");
    }

    @Test
    void rendersListsTasksQuotesCodeTablesAndMedia() throws Exception {
        String doc = """
                {"type":"doc","version":1,"content":[
                  {"type":"bulletList","content":[
                    {"type":"listItem","content":[
                      {"type":"paragraph","content":[{"type":"text","text":"상위"},{"type":"hardBreak"},{"type":"text","text":"이어서"}]},
                      {"type":"orderedList","attrs":{"order":3},"content":[
                        {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"하위"}]}]}
                      ]}
                    ]}
                  ]},
                  {"type":"taskList","content":[
                    {"type":"taskItem","attrs":{"state":"DONE"},"content":[{"type":"text","text":"완료"}]},
                    {"type":"taskItem","attrs":{"state":"TODO"},"content":[{"type":"text","text":"미완료"}]}
                  ]},
                  {"type":"blockquote","content":[{"type":"paragraph","content":[{"type":"text","text":"인용"}]}]},
                  {"type":"codeBlock","attrs":{"language":"python"},"content":[{"type":"text","text":"a = 1\\n*b* = 2"}]},
                  {"type":"rule"},
                  {"type":"table","content":[
                    {"type":"tableRow","content":[
                      {"type":"tableHeader","content":[{"type":"paragraph","content":[{"type":"text","text":"항목"}]}]},
                      {"type":"tableHeader","content":[{"type":"paragraph","content":[{"type":"text","text":"값","marks":[{"type":"strong"}]}]}]}
                    ]},
                    {"type":"tableRow","content":[
                      {"type":"tableCell","content":[{"type":"paragraph","content":[{"type":"text","text":"공수"},{"type":"hardBreak"},{"type":"text","text":"(MD)"}]}]},
                      {"type":"tableCell","content":[{"type":"paragraph","content":[{"type":"text","text":"3|4"}]}]}
                    ]}
                  ]},
                  {"type":"mediaSingle","content":[{"type":"media","attrs":{"id":"x","type":"file"}}]}
                ]}""";

        assertThat(render(doc)).isEqualTo("""
                - 상위\\
                  이어서
                  3. 하위

                * [x] 완료
                * [ ] 미완료

                > 인용

                ```python
                a = 1
                *b* = 2
                ```

                ---

                | 항목 | **값** |
                | --- | --- |
                | 공수 (MD) | 3\\|4 |

                [첨부]""");
    }

    @Test
    void escapesMarkdownCharactersInPlainText() throws Exception {
        String doc = """
                {"type":"doc","content":[{"type":"paragraph","content":[
                  {"type":"text","text":"2*3 <div> __init__ max_attempts ~~x~~ \\\\"}
                ]}]}""";

        assertThat(render(doc)).isEqualTo("2\\*3 \\<div> \\_\\_init\\_\\_ max_attempts \\~\\~x\\~\\~ \\\\");
    }

    @Test
    void keepsTypedListMarkersInParagraphsAsText() throws Exception {
        String doc = """
                {"type":"doc","content":[
                  {"type":"paragraph","content":[
                    {"type":"text","text":"항목:"},{"type":"hardBreak"},{"type":"text","text":"- 첫째"},
                    {"type":"hardBreak"},{"type":"text","text":"2. 둘째"},{"type":"hardBreak"},{"type":"text","text":"# 셋째 > 넷째"}
                  ]},
                  {"type":"paragraph","content":[{"type":"text","text":"1. Bedrock 전환 시 확인된 규칙"}]},
                  {"type":"paragraph","content":[{"type":"text","text":"---"}]}
                ]}""";

        assertThat(render(doc)).isEqualTo("""
                항목:\\
                \\- 첫째\\
                2\\. 둘째\\
                \\# 셋째 > 넷째

                1\\. Bedrock 전환 시 확인된 규칙

                \\---""");
    }

    @Test
    void handlesEmptyAndPlainText() throws Exception {
        assertThat(AdfText.toText(null)).isEmpty();
        assertThat(render("null")).isEmpty();
        assertThat(render("\"  plain text  \"")).isEqualTo("plain text");
        assertThat(render("{\"type\":\"doc\",\"content\":[]}")).isEmpty();
    }
}
