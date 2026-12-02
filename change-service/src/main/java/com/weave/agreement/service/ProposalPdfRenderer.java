package com.weave.agreement.service;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

@Component
public class ProposalPdfRenderer {
    public record Line(String task, String role, String md, String sellingRate, String amount) {}
    public record Document(boolean agreement, boolean internallyApproved, String title, String number, String requestNumber,
            String project, String customer, String recipient, String createdAt, String validUntil, String contract,
            String deliveryImpact, String estimatedCompletion, String hoursPerMd, String totalMd,
            String subtotal, String discount, String contingency, String surcharge,
            String supply, String tax, String total, List<Line> lines) {}

    private final TemplateEngine templates;

    public ProposalPdfRenderer() {
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("agreement/");
        resolver.setSuffix(".xhtml");
        resolver.setTemplateMode(TemplateMode.XML);
        resolver.setCharacterEncoding("UTF-8");
        templates = new TemplateEngine();
        templates.setTemplateResolver(resolver);
    }

    public byte[] render(Document document) {
        var context = new Context(Locale.KOREA);
        context.setVariable("doc", document);
        String html = templates.process("proposal-pdf", context);
        try (var output = new ByteArrayOutputStream()) {
            var builder = new PdfRendererBuilder();
            builder.withHtmlContent(html, null);
            builder.useUriResolver((base, uri) -> null);
            builder.useFont(() -> font("Regular"), "Nanum Gothic", 400, FontStyle.NORMAL, true);
            builder.useFont(() -> font("Bold"), "Nanum Gothic", 700, FontStyle.NORMAL, true);
            builder.toStream(output);
            builder.run();
            return output.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("변경 견적 PDF를 생성하지 못했습니다.", e);
        }
    }

    private static InputStream font(String weight) {
        try {
            return new ClassPathResource("agreement/fonts/NanumGothic-" + weight + ".ttf").getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException("PDF 한글 글꼴을 불러오지 못했습니다.", e);
        }
    }
}

