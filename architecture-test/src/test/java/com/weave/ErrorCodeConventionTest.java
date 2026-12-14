package com.weave;

import com.weave.global.exception.ErrorCode;
import com.weave.global.exception.GlobalErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 오류 코드 규칙 검사 (DB 없이 동작).
 * <ol>
 *   <li>ErrorCode 구현체는 enum이고 {@code global.exception} 또는 {@code <module>.exception} 패키지에 둔다</li>
 *   <li>코드는 의미로 구분한다: {@code 파트접두어_상수이름} (예: COMMON_MEMBER_NOT_FOUND)
 *       — HTTP 상태는 응답 상태 줄에 있으므로 code에 숫자를 넣지 않는다</li>
 *   <li>코드 문자열은 모든 파트를 통틀어 중복될 수 없다</li>
 * </ol>
 */
class ErrorCodeConventionTest {

    private static final String BASE_PACKAGE = "com.weave";

    /** code 안에 HTTP 상태 숫자가 들어간 경우 (예: COMMON_404, MEMBER_NOT_FOUND_404) */
    private static final Pattern HTTP_STATUS_IN_CODE = Pattern.compile(".*_\\d{3}(_.*)?$");

    /** 패키지 첫 단계 → 코드 접두어 */
    private static final Map<String, String> PREFIXES = Map.ofEntries(
            Map.entry("global", "GLOBAL"),
            Map.entry("project", "PROJECT"),
            Map.entry("changerequest", "CR"),
            Map.entry("scope", "SCOPE"),
            Map.entry("estimate", "ESTIMATE"),
            Map.entry("agreement", "AGREEMENT"),
            Map.entry("billing", "BILLING"),
            Map.entry("common", "COMMON"),
            Map.entry("run", "RUN"),
            Map.entry("mail", "MAIL"),
            Map.entry("integration", "INTEGRATION"),
            Map.entry("chat", "CHAT")
    );

    @Test
    void 오류_코드는_파트_접두어와_상수_이름으로_만들고_중복되지_않는다() throws ClassNotFoundException {
        List<Class<?>> errorCodeTypes = findErrorCodeTypes();
        assertTrue(errorCodeTypes.contains(GlobalErrorCode.class),
                "ErrorCode 구현체 스캔 실패: GlobalErrorCode를 찾지 못함");

        List<String> violations = new ArrayList<>();
        Map<String, String> codeOwners = new HashMap<>();

        for (Class<?> type : errorCodeTypes) {
            String typeName = type.getSimpleName();

            if (!type.isEnum()) {
                violations.add(typeName + ": ErrorCode 구현체는 enum이어야 함");
                continue;
            }
            String pkg = type.getPackageName();
            if (!pkg.endsWith(".exception")) {
                violations.add(typeName + ": exception 패키지에 있어야 함 (현재 " + pkg + ")");
            }

            String module = pkg.substring(BASE_PACKAGE.length() + 1).split("\\.")[0];
            String prefix = PREFIXES.get(module);
            if (prefix == null) {
                violations.add(typeName + ": 접두어가 정해지지 않은 패키지 " + module + " (PREFIXES에 추가 필요)");
                continue;
            }
            for (Object constant : type.getEnumConstants()) {
                ErrorCode errorCode = (ErrorCode) constant;
                String where = typeName + "." + ((Enum<?>) constant).name();
                String code = errorCode.getCode();

                String expected = prefix + "_" + ((Enum<?>) constant).name();
                if (!expected.equals(code)) {
                    violations.add(where + ": 코드 " + code + " 는 " + expected + " 이어야 함");
                }
                if (code != null && HTTP_STATUS_IN_CODE.matcher(code).matches()) {
                    violations.add(where + ": 코드에 HTTP 상태 숫자를 넣지 않음 (" + code + ")");
                }

                String previous = codeOwners.putIfAbsent(code, where);
                if (previous != null) {
                    violations.add(where + ": 코드 " + code + " 가 " + previous + " 와 중복");
                }
            }
        }

        assertTrue(violations.isEmpty(), "오류 코드 규칙 위반:\n" + String.join("\n", violations));
    }

    private List<Class<?>> findErrorCodeTypes() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(ErrorCode.class));
        List<Class<?>> types = new ArrayList<>();
        for (BeanDefinition bd : scanner.findCandidateComponents(BASE_PACKAGE)) {
            types.add(Class.forName(bd.getBeanClassName()));
        }
        return types;
    }
}
