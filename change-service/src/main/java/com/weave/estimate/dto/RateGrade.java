package com.weave.estimate.dto;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

public enum RateGrade {
    UNSPECIFIED, JUNIOR, MID, SENIOR;

    private static final Pattern NOTE_PREFIX = Pattern.compile(
            "^(?:전원\\s+)?(UNSPECIFIED|JUNIOR|MID(?:DLE)?|SENIOR|미구분|초급|주니어|중급|미들|미드|고급|시니어)(?=$|[\\s·ㆍ:：,\\-])",
            Pattern.CASE_INSENSITIVE);

    public static Optional<RateGrade> fromLabel(String value) {
        if (value == null) return Optional.empty();
        return Optional.ofNullable(switch (value.strip().toUpperCase(Locale.ROOT)) {
            case "UNSPECIFIED", "미구분" -> UNSPECIFIED;
            case "JUNIOR", "초급", "주니어" -> JUNIOR;
            case "MID", "MIDDLE", "중급", "미들", "미드" -> MID;
            case "SENIOR", "고급", "시니어" -> SENIOR;
            default -> null;
        });
    }

    public static RateGrade fromNote(String value) {
        var match = NOTE_PREFIX.matcher(value == null ? "" : value.strip());
        return match.find() ? fromLabel(match.group(1)).orElse(UNSPECIFIED) : UNSPECIFIED;
    }
}
