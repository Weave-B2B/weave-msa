package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.dto.RateGrade;
import com.weave.project.service.WorkbookRateCardParser.ParseResult;
import com.weave.project.service.WorkbookRateCardParser.SheetStatus;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WorkbookRateCardParserTest {

    private static final Path TEMPLATES_DIR = Path.of("src/test/resources/templates").toAbsolutePath().normalize();

    private static byte[] exampleBytes() throws IOException {
        return Files.readAllBytes(TEMPLATES_DIR.resolve("impact-workbook-example.xlsx"));
    }

    private static byte[] templateBytes() throws IOException {
        return Files.readAllBytes(TEMPLATES_DIR.resolve("impact-workbook-template.xlsx"));
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), zis.readAllBytes());
            }
        }
        return entries;
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] replaceInEntry(byte[] xlsx, String entryName, String target, String replacement)
            throws IOException {
        Map<String, byte[]> entries = unzip(xlsx);
        String xml = new String(entries.get(entryName), StandardCharsets.UTF_8);
        assertThat(xml).contains(target);
        entries.put(entryName, xml.replace(target, replacement).getBytes(StandardCharsets.UTF_8));
        return zip(entries);
    }

    @Test
    @DisplayName("예시 엑셀(impact-workbook-example.xlsx)의 단가표 시트를 정확히 추출한다")
    void parsesExampleWorkbook() throws IOException {
        ParseResult result = WorkbookRateCardParser.parse(exampleBytes());

        assertThat(result.status()).isEqualTo(SheetStatus.READY);
        assertThat(result.errors()).isEmpty();
        assertThat(result.zeroRateWarnings()).isEmpty();
        assertThat(result.rateEffectiveDate()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(result.hoursPerMd()).isEqualByComparingTo("8");
        assertThat(result.rateCurrency()).isEqualTo("KRW");
        assertThat(result.roleRates()).hasSize(5);
        assertThat(result.roleRates().stream().map(WorkbookRateCardParser.ParsedRoleRate::jobRoleCode).toList())
                .containsExactly(JobRoleCode.PM, JobRoleCode.UX, JobRoleCode.FE, JobRoleCode.BE, JobRoleCode.QA);
        var be = result.roleRates().stream().filter(r -> r.jobRoleCode() == JobRoleCode.BE).findFirst().orElseThrow();
        assertThat(be.internalRate()).isEqualByComparingTo("500000");
        assertThat(be.sellingRate()).isEqualByComparingTo("700000");
        assertThat(result.normalizedInputHash()).hasSize(64);
    }

    @Test
    void acceptsOptionalExtendedRoleWithoutRequiringAllOptionalRoles() throws IOException {
        var entries = unzip(exampleBytes());
        String path = "xl/worksheets/sheet6.xml";
        String xml = new String(entries.get(path), StandardCharsets.UTF_8);
        String extra = """
                <x:row r="14"><x:c r="A14" t="str"><x:v>INFRA</x:v></x:c>
                <x:c r="B14" t="str"><x:v>인프라</x:v></x:c>
                <x:c r="C14" t="n"><x:v>240000</x:v></x:c>
                <x:c r="D14" t="n"><x:v>360000</x:v></x:c></x:row>""";
        if (xml.matches("(?s).*<x:row r=\"14\"[^>]*>.*")) {
            xml = xml.replaceFirst("(?s)<x:row r=\"14\"[^>]*>.*?</x:row>", java.util.regex.Matcher.quoteReplacement(extra));
        } else {
            xml = xml.replace("</x:sheetData>", extra + "</x:sheetData>");
        }
        entries.put(path, xml.getBytes(StandardCharsets.UTF_8));
        var parsed = WorkbookRateCardParser.parse(zip(entries));
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.status()).isEqualTo(SheetStatus.READY);
        assertThat(parsed.roleRates()).hasSize(6)
                .filteredOn(row -> row.jobRoleCode() == JobRoleCode.INFRA)
                .allMatch(row -> row.sellingRate().compareTo(new BigDecimal("360000")) == 0);
        assertThat(parsed.normalizedInputHash()).isNotEqualTo(WorkbookRateCardParser.parse(exampleBytes()).normalizedInputHash());
    }

    @Test
    void rejectsForeignCurrencyInNewWorkbook() throws IOException {
        byte[] foreign = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml", ">KRW<", ">USD<");
        assertThat(WorkbookRateCardParser.parse(foreign).errors()).extracting(WorkbookRateCardParser.CellIssue::code)
                .contains("UNSUPPORTED_CURRENCY");
    }

    @Test
    void projectOverrideAllowsOnlySpecifiedRoleRowsButStandardRemainsComplete() throws IOException {
        var entries = unzip(exampleBytes());
        String path = "xl/worksheets/sheet6.xml";
        String xml = new String(entries.get(path), StandardCharsets.UTF_8);
        for (int row : new int[]{9, 10, 11, 13}) {
            xml = xml.replaceAll("<x:row r=\"" + row + "\"[^>]*>.*?</x:row>",
                    "<x:row r=\"" + row + "\"></x:row>");
        }
        entries.put(path, xml.getBytes(StandardCharsets.UTF_8));
        byte[] partial = zip(entries);
        assertThat(WorkbookRateCardParser.parse(partial).status()).isEqualTo(SheetStatus.ERROR);
        var parsed = WorkbookRateCardParser.parseProjectOverride(partial);
        assertThat(parsed.status()).isEqualTo(SheetStatus.READY);
        assertThat(parsed.roleRates()).extracting(WorkbookRateCardParser.ParsedRoleRate::jobRoleCode)
                .containsExactly(JobRoleCode.BE);
    }

    @Test
    void readsLeadingNoteGradeAndPrefersExplicitGradeColumn() throws IOException {
        String sheet = "xl/worksheets/sheet6.xml";
        String noteCell = """
                <x:c r="E12" s="111" t="str"><x:v>전원 초급 · 서버 공통 단가</x:v></x:c>""";
        byte[] withNote = replaceInEntry(exampleBytes(), sheet, "<x:c r=\"E12\" s=\"111\" />", noteCell);
        var fromNote = WorkbookRateCardParser.parse(withNote);
        assertThat(fromNote.errors()).isEmpty();
        assertThat(fromNote.roleRates()).filteredOn(r -> r.jobRoleCode() == JobRoleCode.BE)
                .extracting(WorkbookRateCardParser.ParsedRoleRate::grade).containsExactly(RateGrade.JUNIOR);

        String headingCell = """
                <x:c r="E8" s="116" t="str"><x:v>비고</x:v></x:c>""";
        byte[] withHeading = replaceInEntry(withNote, sheet, headingCell,
                headingCell + """
                        <x:c r="F8" t="str"><x:v>등급</x:v></x:c>""");
        byte[] withExplicit = replaceInEntry(withHeading, sheet, noteCell,
                noteCell + """
                        <x:c r="F12" t="str"><x:v>미드</x:v></x:c>""");
        var fromExplicit = WorkbookRateCardParser.parse(withExplicit);
        assertThat(fromExplicit.errors()).isEmpty();
        assertThat(fromExplicit.roleRates()).filteredOn(r -> r.jobRoleCode() == JobRoleCode.BE)
                .extracting(WorkbookRateCardParser.ParsedRoleRate::grade).containsExactly(RateGrade.MID);
        assertThat(fromExplicit.normalizedInputHash()).isNotEqualTo(fromNote.normalizedInputHash());

        var invalid = WorkbookRateCardParser.parse(replaceInEntry(withExplicit, sheet,
                "<x:v>미드</x:v>", "<x:v>인턴</x:v>"));
        assertThat(invalid.errors()).anyMatch(e -> e.cell().equals("단가표!F12")
                && e.code().equals("UNSUPPORTED_RATE_GRADE"));
    }

    @Test
    void ignoresSeparatedReferenceRatesAndReadsMidFromOfficialRemarks() throws IOException {
        String sheet = "xl/worksheets/sheet6.xml";
        byte[] withOfficialNote = replaceInEntry(exampleBytes(), sheet, "<x:c r=\"E9\" s=\"111\" />",
                """
                <x:c r="E9" t="str"><x:v>미드 · 프로젝트 관리</x:v></x:c>""");
        byte[] withReference = replaceInEntry(withOfficialNote, sheet, "</x:sheetData>",
                """
                <x:row r="99"><x:c r="A99" t="str"><x:v>PM</x:v></x:c>
                <x:c r="C99" t="str"><x:v>35 / 53</x:v></x:c>
                <x:c r="D99" t="str"><x:v>49 / 74</x:v></x:c>
                <x:c r="E99" t="str"><x:v>고급</x:v></x:c></x:row></x:sheetData>""");
        var parsed = WorkbookRateCardParser.parse(withReference);
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.roleRates()).hasSize(5)
                .filteredOn(rate -> rate.jobRoleCode() == JobRoleCode.PM)
                .extracting(WorkbookRateCardParser.ParsedRoleRate::grade).containsExactly(RateGrade.MID);
    }

    @Test
    @DisplayName("B5 수식 캐시값이 오래되어 변조되어도 인력 투입 계획!B4의 실제 숫자를 읽는다")
    void readsReferencedStaffingHoursInsteadOfFormulaCache() throws IOException {
        byte[] tamperedCache = replaceInEntry(
                exampleBytes(),
                "xl/worksheets/sheet6.xml",
                "<x:f>'인력 투입 계획'!B4</x:f><x:v>8</x:v>",
                "<x:f>'인력 투입 계획'!B4</x:f><x:v>99</x:v>"
        );

        ParseResult result = WorkbookRateCardParser.parse(tamperedCache);
        assertThat(result.status()).isEqualTo(SheetStatus.READY);
        assertThat(result.hoursPerMd()).isEqualByComparingTo("8");
    }

    @Test
    @DisplayName("빈 양식(impact-workbook-template.xlsx)은 BLANK(미작성) 상태로 구분한다")
    void distinguishesBlankTemplate() throws IOException {
        ParseResult result = WorkbookRateCardParser.parse(templateBytes());

        assertThat(result.status()).isEqualTo(SheetStatus.BLANK);
        assertThat(result.errors()).isEmpty();
        assertThat(result.normalizedInputHash()).isNull();
    }

    @Test
    @DisplayName("단가표 시트가 없는 엑셀은 MISSING_SHEET로 구분한다")
    void distinguishesMissingRateSheet() throws IOException {
        byte[] noRateSheet = replaceInEntry(
                exampleBytes(),
                "xl/workbook.xml",
                "name=\"단가표\"",
                "name=\"기타\""
        );

        ParseResult result = WorkbookRateCardParser.parse(noRateSheet);
        assertThat(result.status()).isEqualTo(SheetStatus.MISSING_SHEET);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    @DisplayName("650000과 650000.00은 동일한 normalizedInputHash를 만들고 WBS 수정도 해시에 영향을 주지 않는다")
    void normalizedHashIgnoresTrailingZerosAndWbsChanges() throws IOException {
        ParseResult base = WorkbookRateCardParser.parse(exampleBytes());
        byte[] withDecimals = replaceInEntry(
                exampleBytes(),
                "xl/worksheets/sheet6.xml",
                "<x:v>650000</x:v>",
                "<x:v>650000.00</x:v>"
        );
        byte[] withWbsChanged = replaceInEntry(
                exampleBytes(),
                "xl/worksheets/sheet2.xml",
                "<x:v>0.9</x:v>",
                "<x:v>0.95</x:v>"
        );

        assertThat(WorkbookRateCardParser.parse(withDecimals).normalizedInputHash())
                .isEqualTo(base.normalizedInputHash());
        assertThat(WorkbookRateCardParser.parse(withWbsChanged).normalizedInputHash())
                .isEqualTo(base.normalizedInputHash());
    }

    @Test
    @DisplayName("명시적 0원은 오류가 아니라 zeroRateWarnings로 별도 확인을 요구한다")
    void flagsExplicitZeroRateAsWarning() throws IOException {
        byte[] zeroPrice = replaceInEntry(
                exampleBytes(),
                "xl/worksheets/sheet6.xml",
                "<x:c r=\"D13\" s=\"119\" t=\"n\"><x:v>500000</x:v></x:c>",
                "<x:c r=\"D13\" s=\"119\" t=\"n\"><x:v>0</x:v></x:c>"
        );

        ParseResult result = WorkbookRateCardParser.parse(zeroPrice);
        assertThat(result.status()).isEqualTo(SheetStatus.READY);
        assertThat(result.errors()).isEmpty();
        assertThat(result.zeroRateWarnings()).hasSize(1);
        assertThat(result.zeroRateWarnings().getFirst().cell()).isEqualTo("단가표!D13");
        assertThat(result.zeroRateWarnings().getFirst().code()).isEqualTo("EXPLICIT_ZERO_RATE");
    }

    @Test
    @DisplayName("음수·소수 정밀도 초과·임의 수식·직군 중복·외부 연결·매크로를 모두 셀/파일 오류로 거부한다")
    void rejectsInvalidValuesAndUnsafeWorkbooks() throws IOException {
        byte[] negative = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml",
                "<x:v>700000</x:v>", "<x:v>-100</x:v>");
        assertThat(WorkbookRateCardParser.parse(negative).errors())
                .anyMatch(e -> e.cell().equals("단가표!D12") && e.code().equals("NEGATIVE_RATE"));

        byte[] precisionExceeded = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml",
                "<x:v>700000</x:v>", "<x:v>700000.123</x:v>");
        assertThat(WorkbookRateCardParser.parse(precisionExceeded).errors())
                .anyMatch(e -> e.cell().equals("단가표!D12") && e.code().equals("RATE_PRECISION_EXCEEDED"));

        byte[] arbitraryFormula = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml",
                "<x:v>700000</x:v>", "<x:f>SUM(C9:C13)</x:f><x:v>700000</x:v>");
        assertThat(WorkbookRateCardParser.parse(arbitraryFormula).errors())
                .anyMatch(e -> e.cell().equals("단가표!D12") && e.code().equals("FORMULA_NOT_ALLOWED"));

        byte[] duplicateRole = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml",
                "<x:v>QA</x:v>", "<x:v>BE</x:v>");
        assertThat(WorkbookRateCardParser.parse(duplicateRole).errors())
                .anyMatch(e -> e.code().equals("DUPLICATE_ROLE_CODE"));

        Map<String, byte[]> withMacro = unzip(exampleBytes());
        withMacro.put("xl/vbaProject.bin", new byte[]{1, 2, 3});
        assertThat(WorkbookRateCardParser.parse(zip(withMacro)).errors())
                .anyMatch(e -> e.code().equals("UNSAFE_XLSX"));

        byte[] externalLink = replaceInEntry(exampleBytes(), "xl/_rels/workbook.xml.rels",
                "Target=\"/xl/styles.xml\"", "Target=\"http://evil.example/a.xml\" TargetMode=\"External\"");
        assertThat(WorkbookRateCardParser.parse(externalLink).errors())
                .anyMatch(e -> e.code().equals("EXTERNAL_LINK_NOT_ALLOWED"));

        byte[] mismatchedHours = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml",
                "<x:f>'인력 투입 계획'!B4</x:f><x:v>8</x:v>", "<x:v>6</x:v>");
        assertThat(WorkbookRateCardParser.parse(mismatchedHours).errors())
                .anyMatch(e -> e.cell().equals("단가표!B5") && e.code().equals("HOURS_PER_MD_MISMATCH"));
    }
}
