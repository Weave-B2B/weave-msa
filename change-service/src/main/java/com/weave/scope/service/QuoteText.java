package com.weave.scope.service;

import java.util.regex.Pattern;

/**
 * 인용문이 청크 본문에 있는지 확인 (C-07 수동 근거, AI 결과 처리기가 함께 쓴다)
 *
 * 양쪽의 공백(띄어쓰기·줄바꿈·탭)을 모두 빼고 비교한다. 문서 추출 때 줄바꿈·띄어쓰기가 원문과 달라질 수 있어서다.
 */
final class QuoteText {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private QuoteText() {
    }

    static boolean isIn(String quote, String chunkText) {
        return removeWhitespace(chunkText).contains(removeWhitespace(quote));
    }

    private static String removeWhitespace(String text) {
        return text == null ? "" : WHITESPACE.matcher(text).replaceAll("");
    }
}
