package com.weave.project.service;

import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.dto.RateGrade;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * IMPACT_WORKBOOK XLSX에서 '단가표' 시트를 결정론적으로 추출·검증한다.
 * 외부 연결·매크로·XXE·임의 수식 실행을 차단하고, B5의 허용된 내부 참조('인력 투입 계획'!B4)만
 * 참조 대상 셀의 상수 숫자로 직접 읽는다.
 */
public final class WorkbookRateCardParser {

    public static final int MAX_FILE_BYTES = 10_485_760;
    private static final int MAX_ZIP_ENTRIES = 1_000;
    private static final long MAX_UNCOMPRESSED_BYTES = 26_214_400L;
    private static final int MAX_XML_BYTES = 4_194_304;

    private static final String SHEET_RATE_CARD = "단가표";
    private static final String SHEET_STAFFING = "인력 투입 계획";
    private static final String NS_MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern INTEGER_SERIAL_PATTERN = Pattern.compile("^\\d+(\\.0+)?$");
    private static final BigDecimal MAX_HOURS_PER_MD = new BigDecimal("24");
    private static final BigDecimal MAX_RATE_VALUE = new BigDecimal("9999999999999999.99");

    private WorkbookRateCardParser() {
    }

    public enum SheetStatus {
        READY,
        MISSING_SHEET,
        BLANK,
        ERROR
    }

    public record CellIssue(String cell, String code, String message) {
    }

    public record ParsedRoleRate(
            int rowNumber,
            JobRoleCode jobRoleCode,
            String displayName,
            BigDecimal internalRate,
            BigDecimal sellingRate,
            String note,
            RateGrade grade
    ) {
    }

    record RoleGradeKey(JobRoleCode role, RateGrade grade) {
    }

    public record ParseResult(
            SheetStatus status,
            LocalDate rateEffectiveDate,
            BigDecimal hoursPerMd,
            BigDecimal staffingHoursPerMd,
            String rateCurrency,
            List<ParsedRoleRate> roleRates,
            List<CellIssue> errors,
            List<CellIssue> zeroRateWarnings,
            String normalizedInputHash
    ) {
    }

    private record CellValue(String raw, String formula) {
        boolean hasFormula() {
            return formula != null && !formula.isBlank();
        }

        String trimmed() {
            return raw == null ? "" : raw.trim();
        }
    }

    public static ParseResult parse(byte[] xlsxBytes) {
        return parse(xlsxBytes, false);
    }

    /** Project special terms can contain only the role/grade rows being overridden. */
    public static ParseResult parseProjectOverride(byte[] xlsxBytes) {
        return parse(xlsxBytes, true);
    }

    private static ParseResult parse(byte[] xlsxBytes, boolean partial) {
        if (xlsxBytes == null || xlsxBytes.length == 0) {
            return errorResult("FILE", "EMPTY_FILE", "엑셀 파일 내용이 비어 있습니다.");
        }
        if (xlsxBytes.length > MAX_FILE_BYTES) {
            return errorResult("FILE", "FILE_TOO_LARGE", "엑셀 파일 크기는 10MB 이하여야 합니다.");
        }

        Map<String, byte[]> entries;
        try {
            entries = readZipSafely(xlsxBytes);
        } catch (ParseSecurityException e) {
            return errorResult("FILE", e.code, e.getMessage());
        } catch (IOException e) {
            return errorResult("FILE", "INVALID_XLSX", "XLSX 파일 형식이 올바르지 않습니다.");
        }

        try {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                if (entry.getKey().endsWith(".rels")) {
                    Document relDoc = parseXmlSafely(entry.getValue());
                    NodeList rels = relDoc.getElementsByTagName("*");
                    for (int i = 0; i < rels.getLength(); i++) {
                        Element el = (Element) rels.item(i);
                        if ("Relationship".equals(el.getLocalName())
                                && "External".equalsIgnoreCase(el.getAttribute("TargetMode"))) {
                            return errorResult("FILE", "EXTERNAL_LINK_NOT_ALLOWED",
                                    "외부 연결이 포함된 엑셀 파일은 사용할 수 없습니다.");
                        }
                    }
                }
            }

            List<String> sharedStrings = List.of();
            if (entries.containsKey("xl/sharedStrings.xml")) {
                sharedStrings = readSharedStrings(parseXmlSafely(entries.get("xl/sharedStrings.xml")));
            }

            byte[] workbookBytes = entries.get("xl/workbook.xml");
            byte[] relsBytes = entries.get("xl/_rels/workbook.xml.rels");
            if (workbookBytes == null || relsBytes == null) {
                return errorResult("FILE", "INVALID_XLSX", "XLSX workbook 구조를 읽을 수 없습니다.");
            }

            Document workbookDoc = parseXmlSafely(workbookBytes);
            NodeList props = workbookDoc.getElementsByTagNameNS(NS_MAIN, "workbookPr");
            if (props.getLength() > 0) {
                Element prop = (Element) props.item(0);
                String date1904 = prop.getAttribute("date1904");
                if ("1".equals(date1904) || "true".equalsIgnoreCase(date1904)) {
                    return errorResult("FILE", "DATE_1904_UNSUPPORTED",
                            "1904 날짜 체계는 지원하지 않습니다. 표준 XLSX로 저장해 주세요.");
                }
            }

            Map<String, String> relTargets = readRelTargets(parseXmlSafely(relsBytes));
            Map<String, String> sheetPaths = new LinkedHashMap<>();
            NodeList sheetNodes = workbookDoc.getElementsByTagNameNS(NS_MAIN, "sheet");
            for (int i = 0; i < sheetNodes.getLength(); i++) {
                Element sheet = (Element) sheetNodes.item(i);
                String name = sheet.getAttribute("name");
                String relId = sheet.getAttributeNS(NS_REL, "id");
                if (relId == null || relId.isBlank()) {
                    relId = sheet.getAttribute("r:id");
                }
                String target = relTargets.get(relId);
                if (name != null && target != null) {
                    sheetPaths.put(name, normalizeZipPath(target));
                }
            }

            if (!sheetPaths.containsKey(SHEET_RATE_CARD)) {
                return new ParseResult(SheetStatus.MISSING_SHEET, null, null, null, null,
                        List.of(), List.of(), List.of(), null);
            }

            Map<String, CellValue> rateCells = readSheetCells(entries.get(sheetPaths.get(SHEET_RATE_CARD)), sharedStrings);
            Map<String, CellValue> staffingCells = sheetPaths.containsKey(SHEET_STAFFING)
                    ? readSheetCells(entries.get(sheetPaths.get(SHEET_STAFFING)), sharedStrings)
                    : Map.of();

            return extractRateCard(rateCells, staffingCells, partial);
        } catch (ParseSecurityException e) {
            return errorResult("FILE", e.code, e.getMessage());
        } catch (Exception e) {
            return errorResult("FILE", "INVALID_XLSX", "XLSX 내용을 읽을 수 없습니다. 단가표 양식을 확인해 주세요.");
        }
    }

    private static ParseResult extractRateCard(Map<String, CellValue> rateCells, Map<String, CellValue> staffingCells, boolean partial) {
        if (isBlankRateSheet(rateCells)) {
            return new ParseResult(SheetStatus.BLANK, null, null, null, null,
                    List.of(), List.of(), List.of(), null);
        }

        List<CellIssue> errors = new ArrayList<>();
        List<CellIssue> zeroWarnings = new ArrayList<>();

        // 1) 단가표!B4: 적용 시작일
        LocalDate effectiveDate = parseDateCell(rateCells.get("B4"), SHEET_RATE_CARD + "!B4", errors);

        // 2) 인력 투입 계획!B4 (있으면 읽음) 및 단가표!B5: 1MD 기준 시간
        BigDecimal staffingHours = null;
        if (staffingCells.containsKey("B4")) {
            CellValue staffB4 = staffingCells.get("B4");
            if (staffB4 != null && !staffB4.trimmed().isEmpty()) {
                staffingHours = parseHoursCell(staffB4, SHEET_STAFFING + "!B4", errors, false);
            }
        }
        BigDecimal hoursPerMd = parseHoursPerMd(rateCells.get("B5"), staffingCells.get("B4"), staffingHours, errors);

        // 3) 단가표!B6: 통화
        String currency = parseCurrencyCell(rateCells.get("B6"), SHEET_RATE_CARD + "!B6", errors);

        String gradeColumn = rateCells.entrySet().stream()
                .filter(e -> e.getKey().matches("[A-Z]+8"))
                .filter(e -> Set.of("등급", "grade").contains(e.getValue().trimmed().toLowerCase(Locale.ROOT)))
                .map(e -> e.getKey().substring(0, e.getKey().length() - 1)).findFirst().orElse(null);
        // 기존 A:E 열의 순서를 유지하며 등급 열은 그 사이 또는 비고 뒤에 둘 수 있다.
        List<String> cols = List.of("A", "B", "C", "D", "E", "F").stream()
                .filter(col -> !col.equals(gradeColumn)).limit(5).toList();
        String codeCol = cols.get(0), nameCol = cols.get(1), costCol = cols.get(2);
        String priceCol = cols.get(3), noteCol = cols.get(4);

        Map<RoleGradeKey, ParsedRoleRate> byRoleGrade = new HashMap<>();
        Set<JobRoleCode> foundRoles = EnumSet.noneOf(JobRoleCode.class);
        for (int row = 9; ; row++) {
            String codeCellRef = SHEET_RATE_CARD + "!" + codeCol + row;
            String nameCellRef = SHEET_RATE_CARD + "!" + nameCol + row;
            String costCellRef = SHEET_RATE_CARD + "!" + costCol + row;
            String priceCellRef = SHEET_RATE_CARD + "!" + priceCol + row;
            String noteCellRef = SHEET_RATE_CARD + "!" + noteCol + row;

            CellValue codeCell = rateCells.get(codeCol + row);
            CellValue nameCell = rateCells.get(nameCol + row);
            CellValue costCell = rateCells.get(costCol + row);
            CellValue priceCell = rateCells.get(priceCol + row);
            CellValue noteCell = rateCells.get(noteCol + row);

            String codeStr = codeCell == null ? "" : codeCell.trimmed().toUpperCase(Locale.ROOT);
            // 공식 단가 행은 연속된다. 빈 구분 행 또는 하단 설명부터는 참고 정보다.
            if (row > 13 && blank(costCell) && blank(priceCell)
                    && !codeStr.matches("[A-Z][A-Z0-9_]{1,49}") && (codeCell == null || !codeCell.hasFormula())) break;
            if (partial && blank(codeCell) && blank(nameCell) && blank(costCell) && blank(priceCell)
                    && blank(noteCell) && (gradeColumn == null || blank(rateCells.get(gradeColumn + row)))) {
                continue;
            }
            if (codeCell != null && codeCell.hasFormula()) {
                errors.add(new CellIssue(codeCellRef, "FORMULA_NOT_ALLOWED", "직군 코드에는 수식을 사용할 수 없습니다."));
                continue;
            }
            if (codeStr.isEmpty()) {
                errors.add(new CellIssue(codeCellRef, "ROLE_CODE_MISSING", "직군 코드(PM/UX/FE/BE/QA)가 비어 있습니다."));
                continue;
            }
            JobRoleCode roleCode;
            try {
                roleCode = JobRoleCode.valueOf(codeStr);
            } catch (IllegalArgumentException e) {
                errors.add(new CellIssue(codeCellRef, "UNSUPPORTED_ROLE_CODE",
                        "지원하지 않는 직군 코드입니다: " + codeStr));
                continue;
            }

            String note = noteCell == null ? "" : noteCell.trimmed();
            RateGrade grade = RateGrade.fromNote(note);
            CellValue gradeCell = gradeColumn == null ? null : rateCells.get(gradeColumn + row);
            if (!blank(gradeCell)) {
                String gradeCellRef = SHEET_RATE_CARD + "!" + gradeColumn + row;
                if (gradeCell.hasFormula()) {
                    errors.add(new CellIssue(gradeCellRef, "FORMULA_NOT_ALLOWED", "등급에는 수식을 사용할 수 없습니다."));
                    continue;
                }
                grade = RateGrade.fromLabel(gradeCell.trimmed()).orElse(null);
                if (grade == null) {
                    errors.add(new CellIssue(gradeCellRef, "UNSUPPORTED_RATE_GRADE", "지원하지 않는 등급입니다."));
                    continue;
                }
            }

            var key = new RoleGradeKey(roleCode, grade);
            if (byRoleGrade.containsKey(key)) {
                errors.add(new CellIssue(codeCellRef, "DUPLICATE_ROLE_CODE",
                        "같은 직군과 등급의 단가가 중복되었습니다. " + roleCode.name() + " " + grade.name()));
                continue;
            }
            if (nameCell != null && nameCell.hasFormula()) {
                errors.add(new CellIssue(nameCellRef, "FORMULA_NOT_ALLOWED", "직군명에는 수식을 사용할 수 없습니다."));
            }
            if (noteCell != null && noteCell.hasFormula()) {
                errors.add(new CellIssue(noteCellRef, "FORMULA_NOT_ALLOWED", "비고에는 수식을 사용할 수 없습니다."));
            }

            BigDecimal internalRate = parseRateCell(costCell, costCellRef, roleCode, "내부 원가", errors, zeroWarnings);
            BigDecimal sellingRate = parseRateCell(priceCell, priceCellRef, roleCode, "판매 단가", errors, zeroWarnings);
            String displayName = nameCell == null ? "" : nameCell.trimmed();
            byRoleGrade.put(key, new ParsedRoleRate(row, roleCode, displayName, internalRate, sellingRate, note, grade));
            foundRoles.add(roleCode);
        }

        Set<JobRoleCode> missing = JobRoleCode.requiredRoles();
        missing.removeAll(foundRoles);
        if (!partial && !missing.isEmpty()) {
            String joined = String.join(", ", missing.stream().map(Enum::name).toList());
            errors.add(new CellIssue(SHEET_RATE_CARD + "!A9", "ROLE_CODE_MISSING",
                    "필수 직군 단가가 누락되었습니다: " + joined));
        }

        if (partial && byRoleGrade.isEmpty()) {
            errors.add(new CellIssue(SHEET_RATE_CARD + "!A9", "ROLE_CODE_MISSING", "특약 단가를 한 행 이상 입력해 주세요."));
        }

        List<ParsedRoleRate> ordered = byRoleGrade.values().stream()
                .sorted(Comparator.comparing(ParsedRoleRate::jobRoleCode).thenComparing(ParsedRoleRate::grade))
                .toList();

        if (!errors.isEmpty()) {
            return new ParseResult(SheetStatus.ERROR, effectiveDate, hoursPerMd, staffingHours, currency,
                    ordered, List.copyOf(errors), List.copyOf(zeroWarnings), null);
        }

        String normalizedHash = computeNormalizedHash(effectiveDate, currency, hoursPerMd, ordered);
        return new ParseResult(SheetStatus.READY, effectiveDate, hoursPerMd, staffingHours, currency,
                ordered, List.of(), List.copyOf(zeroWarnings), normalizedHash);
    }

    private static boolean blank(CellValue value) {
        return value == null || (!value.hasFormula() && value.trimmed().isEmpty());
    }

    private static boolean isBlankRateSheet(Map<String, CellValue> rateCells) {
        CellValue b4 = rateCells.get("B4");
        if (b4 != null && (!b4.trimmed().isEmpty() || b4.hasFormula())) {
            return false;
        }
        for (int row = 9; row <= 13; row++) {
            for (String col : List.of("C", "D")) {
                CellValue c = rateCells.get(col + row);
                if (c != null && (!c.trimmed().isEmpty() || c.hasFormula())) {
                    return false;
                }
            }
        }
        return true;
    }

    private static LocalDate parseDateCell(CellValue cell, String cellRef, List<CellIssue> errors) {
        if (cell == null || (cell.trimmed().isEmpty() && !cell.hasFormula())) {
            errors.add(new CellIssue(cellRef, "EFFECTIVE_DATE_REQUIRED", "단가 적용 시작일을 입력해 주세요."));
            return null;
        }
        if (cell.hasFormula()) {
            errors.add(new CellIssue(cellRef, "FORMULA_NOT_ALLOWED", "적용 시작일에는 수식을 사용할 수 없습니다."));
            return null;
        }
        String raw = cell.trimmed();
        if (INTEGER_SERIAL_PATTERN.matcher(raw).matches()) {
            try {
                long serial = new BigDecimal(raw).longValueExact();
                if (serial <= 0 || serial > 2958465L) {
                    errors.add(new CellIssue(cellRef, "INVALID_DATE", "적용 시작일 날짜 범위가 올바르지 않습니다."));
                    return null;
                }
                return EXCEL_EPOCH.plusDays(serial);
            } catch (ArithmeticException e) {
                errors.add(new CellIssue(cellRef, "INVALID_DATE", "적용 시작일 날짜 형식이 올바르지 않습니다."));
                return null;
            }
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException e) {
            errors.add(new CellIssue(cellRef, "INVALID_DATE",
                    "적용 시작일은 YYYY-MM-DD 또는 엑셀 날짜 형식이어야 합니다: " + raw));
            return null;
        }
    }

    private static BigDecimal parseHoursPerMd(
            CellValue b5,
            CellValue staffingB4,
            BigDecimal staffingHours,
            List<CellIssue> errors
    ) {
        String cellRef = SHEET_RATE_CARD + "!B5";
        if (b5 == null || (b5.trimmed().isEmpty() && !b5.hasFormula())) {
            errors.add(new CellIssue(cellRef, "HOURS_PER_MD_REQUIRED", "1 MD 기준 시간(h)을 입력해 주세요."));
            return null;
        }
        if (b5.hasFormula()) {
            if (!isAllowedHoursFormula(b5.formula())) {
                errors.add(new CellIssue(cellRef, "FORMULA_NOT_ALLOWED",
                        "1 MD 기준 시간에는 '인력 투입 계획'!B4 참조 수식 또는 상수 숫자만 허용됩니다."));
                return null;
            }
            if (staffingB4 == null || (staffingB4.trimmed().isEmpty() && !staffingB4.hasFormula())) {
                errors.add(new CellIssue(SHEET_STAFFING + "!B4", "HOURS_PER_MD_REQUIRED",
                        "인력 투입 계획!B4에 1 MD 기준 시간이 없습니다."));
                return null;
            }
            if (staffingB4.hasFormula()) {
                errors.add(new CellIssue(SHEET_STAFFING + "!B4", "FORMULA_NOT_ALLOWED",
                        "인력 투입 계획!B4에는 상수 숫자를 입력해 주세요."));
                return null;
            }
            // 수식 캐시값을 신뢰하지 않고 참조 대상인 인력 투입 계획!B4 값을 그대로 사용한다.
            return staffingHours;
        }
        BigDecimal direct = parseHoursCell(b5, cellRef, errors, true);
        if (direct != null && staffingHours != null && direct.compareTo(staffingHours) != 0) {
            errors.add(new CellIssue(cellRef, "HOURS_PER_MD_MISMATCH",
                    "단가표!B5(" + normalizeDecimal(direct) + "h)와 인력 투입 계획!B4("
                            + normalizeDecimal(staffingHours) + "h)가 다릅니다."));
            return null;
        }
        return direct;
    }

    private static boolean isAllowedHoursFormula(String formula) {
        String normalized = formula.trim();
        if (normalized.startsWith("=")) {
            normalized = normalized.substring(1).trim();
        }
        return "'인력 투입 계획'!B4".equals(normalized)
                || "'인력 투입 계획'!$B$4".equals(normalized);
    }

    private static BigDecimal parseHoursCell(CellValue cell, String cellRef, List<CellIssue> errors, boolean rejectFormula) {
        if (rejectFormula && cell.hasFormula()) {
            errors.add(new CellIssue(cellRef, "FORMULA_NOT_ALLOWED", "수식은 허용되지 않습니다."));
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(cell.trimmed());
        } catch (NumberFormatException e) {
            errors.add(new CellIssue(cellRef, "INVALID_HOURS_PER_MD", "1 MD 기준 시간은 숫자여야 합니다."));
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0 || value.compareTo(MAX_HOURS_PER_MD) > 0) {
            errors.add(new CellIssue(cellRef, "INVALID_HOURS_PER_MD", "1 MD 기준 시간은 0 초과 24 이하이어야 합니다."));
            return null;
        }
        if (normalizedScale(value) > 2) {
            errors.add(new CellIssue(cellRef, "INVALID_PRECISION", "1 MD 기준 시간은 소수 둘째 자리까지만 허용됩니다."));
            return null;
        }
        return value.stripTrailingZeros();
    }

    private static String parseCurrencyCell(CellValue cell, String cellRef, List<CellIssue> errors) {
        if (cell == null || (cell.trimmed().isEmpty() && !cell.hasFormula())) {
            errors.add(new CellIssue(cellRef, "CURRENCY_REQUIRED", "통화 코드를 입력해 주세요."));
            return null;
        }
        if (cell.hasFormula()) {
            errors.add(new CellIssue(cellRef, "FORMULA_NOT_ALLOWED", "통화 셀에는 수식을 사용할 수 없습니다."));
            return null;
        }
        String raw = cell.trimmed();
        if (!CURRENCY_PATTERN.matcher(raw).matches()) {
            errors.add(new CellIssue(cellRef, "INVALID_CURRENCY",
                    "통화는 대문자 3자리 코드여야 합니다(예: KRW): " + raw));
            return null;
        }
        if (!"KRW".equals(raw)) {
            errors.add(new CellIssue(cellRef, "UNSUPPORTED_CURRENCY", "현재 산정은 KRW 통화만 지원합니다."));
            return null;
        }
        return raw;
    }

    private static BigDecimal parseRateCell(
            CellValue cell,
            String cellRef,
            JobRoleCode roleCode,
            String label,
            List<CellIssue> errors,
            List<CellIssue> zeroWarnings
    ) {
        if (cell == null || (cell.trimmed().isEmpty() && !cell.hasFormula())) {
            errors.add(new CellIssue(cellRef, "RATE_REQUIRED",
                    roleCode.name() + " " + label + "가 비어 있습니다. 0원은 숫자 0을 명시적으로 입력해 주세요."));
            return null;
        }
        if (cell.hasFormula()) {
            errors.add(new CellIssue(cellRef, "FORMULA_NOT_ALLOWED",
                    roleCode.name() + " " + label + "에는 수식을 사용할 수 없습니다."));
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(cell.trimmed());
        } catch (NumberFormatException e) {
            errors.add(new CellIssue(cellRef, "INVALID_RATE",
                    roleCode.name() + " " + label + "는 숫자여야 합니다: " + cell.trimmed()));
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            errors.add(new CellIssue(cellRef, "NEGATIVE_RATE",
                    roleCode.name() + " " + label + "는 0 이상이어야 합니다."));
            return null;
        }
        if (normalizedScale(value) > 2) {
            errors.add(new CellIssue(cellRef, "RATE_PRECISION_EXCEEDED",
                    roleCode.name() + " " + label + "는 소수 둘째 자리까지만 입력할 수 있습니다."));
            return null;
        }
        if (value.compareTo(MAX_RATE_VALUE) > 0) {
            errors.add(new CellIssue(cellRef, "RATE_OUT_OF_RANGE",
                    roleCode.name() + " " + label + "가 허용 금액 범위를 초과했습니다."));
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            zeroWarnings.add(new CellIssue(cellRef, "EXPLICIT_ZERO_RATE",
                    roleCode.name() + " " + label + "가 0으로 입력되었습니다. 의도된 값인지 확인해 주세요."));
            return BigDecimal.ZERO;
        }
        return value.stripTrailingZeros();
    }

    private static int normalizedScale(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return Math.max(0, stripped.scale());
    }

    public static String normalizeDecimal(BigDecimal value) {
        if (value == null) {
            return "";
        }
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    public static String computeNormalizedHash(
            LocalDate effectiveDate,
            String currency,
            BigDecimal hoursPerMd,
            List<ParsedRoleRate> roleRates
    ) {
        Map<RoleGradeKey, ParsedRoleRate> byRoleGrade = new HashMap<>();
        for (ParsedRoleRate r : roleRates) {
            byRoleGrade.put(new RoleGradeKey(r.jobRoleCode(), r.grade()), r);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("effectiveDate=").append(effectiveDate)
                .append("|currency=").append(currency)
                .append("|hoursPerMd=").append(normalizeDecimal(hoursPerMd));
        for (JobRoleCode code : JobRoleCode.values()) {
            // Preserve old five-role normalized hashes, including partial overrides.
            if (!JobRoleCode.requiredRoles().contains(code)
                    && roleRates.stream().noneMatch(row -> row.jobRoleCode() == code)) continue;
            ParsedRoleRate r = byRoleGrade.get(new RoleGradeKey(code, RateGrade.UNSPECIFIED));
            sb.append('|').append(code.name()).append('=')
                    .append(normalizeDecimal(r == null ? null : r.internalRate()))
                    .append(':')
                    .append(normalizeDecimal(r == null ? null : r.sellingRate()));
            for (RateGrade grade : RateGrade.values()) {
                if (grade == RateGrade.UNSPECIFIED) continue;
                ParsedRoleRate graded = byRoleGrade.get(new RoleGradeKey(code, grade));
                if (graded != null) {
                    sb.append('|').append(code.name()).append('/').append(grade).append('=')
                            .append(normalizeDecimal(graded.internalRate())).append(':')
                            .append(normalizeDecimal(graded.sellingRate()));
                }
            }
        }
        return sha256Hex(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static String computeNormalizedHash(RateCardVersion version, List<RoleRate> roleRates) {
        List<ParsedRoleRate> mapped = roleRates.stream()
                .map(r -> new ParsedRoleRate(0, r.getJobRole().getJobRoleCode(),
                        r.getJobRole().getJobRoleName(), r.getInternalRate(), r.getSellingRate(), "", r.getGrade()))
                .toList();
        return computeNormalizedHash(version.getRateEffectiveDate(), version.getRateCurrency(),
                version.getHoursPerMd(), mapped);
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Map<String, byte[]> readZipSafely(byte[] data) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        Set<String> seen = new HashSet<>();
        int count = 0;
        long totalBytes = 0L;

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                count++;
                if (count > MAX_ZIP_ENTRIES) {
                    throw new ParseSecurityException("ZIP_LIMIT_EXCEEDED", "엑셀 압축 항목 수 제한을 초과했습니다.");
                }
                String name = entry.getName();
                if (name == null || name.startsWith("/") || name.contains("\\")
                        || List.of(name.split("/")).contains("..")
                        || name.toLowerCase(Locale.ROOT).contains("vbaproject")) {
                    throw new ParseSecurityException("UNSAFE_XLSX", "허용되지 않는 엑셀 파일 구성(매크로/경로)입니다.");
                }
                if (!seen.add(name)) {
                    throw new ParseSecurityException("DUPLICATE_ZIP_ENTRY", "중복된 압축 항목이 포함된 엑셀입니다.");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zis.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                        throw new ParseSecurityException("ZIP_LIMIT_EXCEEDED", "엑셀 압축 해제 크기 제한을 초과했습니다.");
                    }
                    out.write(buffer, 0, read);
                }
                entries.put(name, out.toByteArray());
            }
        }
        return entries;
    }

    private static Document parseXmlSafely(byte[] xmlBytes) throws IOException, SAXException, ParserConfigurationException {
        if (xmlBytes == null || xmlBytes.length > MAX_XML_BYTES) {
            throw new ParseSecurityException("XML_LIMIT_EXCEEDED", "허용되지 않는 엑셀 XML 크기입니다.");
        }
        String head = new String(xmlBytes, 0, Math.min(xmlBytes.length, 4096), StandardCharsets.UTF_8)
                .toUpperCase(Locale.ROOT);
        if (head.contains("<!DOCTYPE") || head.contains("<!ENTITY")) {
            throw new ParseSecurityException("UNSAFE_XML", "허용되지 않는 엑셀 XML 선언이 포함되어 있습니다.");
        }
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new ByteArrayInputStream(xmlBytes));
    }

    private static List<String> readSharedStrings(Document doc) {
        NodeList sis = doc.getElementsByTagNameNS(NS_MAIN, "si");
        List<String> result = new ArrayList<>(sis.getLength());
        for (int i = 0; i < sis.getLength(); i++) {
            result.add(sis.item(i).getTextContent());
        }
        return result;
    }

    private static Map<String, String> readRelTargets(Document doc) {
        Map<String, String> result = new HashMap<>();
        NodeList nodes = doc.getElementsByTagName("*");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            if ("Relationship".equals(el.getLocalName())) {
                result.put(el.getAttribute("Id"), el.getAttribute("Target"));
            }
        }
        return result;
    }

    private static String normalizeZipPath(String target) {
        String path = target.startsWith("/") ? target.substring(1) : "xl/" + target;
        List<String> parts = new ArrayList<>();
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || ".".equals(seg)) {
                continue;
            }
            if ("..".equals(seg)) {
                if (!parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                }
            } else {
                parts.add(seg);
            }
        }
        return String.join("/", parts);
    }

    private static Map<String, CellValue> readSheetCells(byte[] sheetBytes, List<String> sharedStrings)
            throws IOException, SAXException, ParserConfigurationException {
        if (sheetBytes == null) {
            return Map.of();
        }
        Document doc = parseXmlSafely(sheetBytes);
        Map<String, CellValue> cells = new HashMap<>();
        NodeList cNodes = doc.getElementsByTagNameNS(NS_MAIN, "c");
        for (int i = 0; i < cNodes.getLength(); i++) {
            Element c = (Element) cNodes.item(i);
            String ref = c.getAttribute("r");
            if (ref == null || ref.isBlank()) {
                continue;
            }
            String type = c.getAttribute("t");
            String formula = null;
            String raw = "";
            NodeList children = c.getChildNodes();
            for (int j = 0; j < children.getLength(); j++) {
                Node child = children.item(j);
                if (child.getNodeType() != Node.ELEMENT_NODE) {
                    continue;
                }
                String local = child.getLocalName();
                if ("f".equals(local)) {
                    formula = child.getTextContent();
                } else if ("v".equals(local)) {
                    raw = child.getTextContent();
                } else if ("is".equals(local) && "inlineStr".equals(type)) {
                    raw = child.getTextContent();
                }
            }
            if ("s".equals(type) && !raw.isBlank()) {
                int idx = Integer.parseInt(raw.trim());
                raw = idx >= 0 && idx < sharedStrings.size() ? sharedStrings.get(idx) : "";
            }
            cells.put(ref.toUpperCase(Locale.ROOT), new CellValue(raw, formula));
        }
        return cells;
    }

    private static ParseResult errorResult(String cell, String code, String message) {
        return new ParseResult(SheetStatus.ERROR, null, null, null, null,
                List.of(), List.of(new CellIssue(cell, code, message)), List.of(), null);
    }

    private static final class ParseSecurityException extends RuntimeException {
        private final String code;

        private ParseSecurityException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
