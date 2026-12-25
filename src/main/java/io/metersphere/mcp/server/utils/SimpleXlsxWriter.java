package io.metersphere.mcp.server.utils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 极简 OOXML (.xlsx) 写出器，仅依赖 JDK。
 *
 * <p>只支持单个工作表、inline string 单元格、粗体表头和自动换行；
 * 用于导出测试计划功能用例，避免为一次导出引入 POI 等重依赖。</p>
 */
public final class SimpleXlsxWriter {

    private static final int MAX_CELL_CHARS = 32767;
    private static final int MAX_COLUMN_WIDTH = 60;
    private static final int MIN_COLUMN_WIDTH = 10;
    private static final int WIDTH_SAMPLE_ROWS = 500;
    private static final String SHEET_NAME = "功能用例";

    private static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
            <Default Extension="xml" ContentType="application/xml"/>
            <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
            <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
            </Types>
            """;

    private static final String ROOT_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
            """;

    private static final String WORKBOOK = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
            <sheets>
            <sheet name="%s" sheetId="1" r:id="rId1"/>
            </sheets>
            </workbook>
            """.formatted(escapeXml(SHEET_NAME));

    private static final String WORKBOOK_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>
            """;

    private static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            <fonts count="2">
            <font><sz val="11"/><name val="Calibri"/></font>
            <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
            </fonts>
            <fills count="3">
            <fill><patternFill patternType="none"/></fill>
            <fill><patternFill patternType="gray125"/></fill>
            <fill><patternFill patternType="solid"><fgColor rgb="FF1F4E79"/><bgColor indexed="64"/></patternFill></fill>
            </fills>
            <borders count="1">
            <border><left/><right/><top/><bottom/><diagonal/></border>
            </borders>
            <cellStyleXfs count="1">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
            </cellStyleXfs>
            <cellXfs count="3">
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
            <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf>
            </cellXfs>
            <cellStyles count="1">
            <cellStyle name="Normal" xfId="0" builtinId="0"/>
            </cellStyles>
            </styleSheet>
            """;

    private SimpleXlsxWriter() {
    }

    /**
     * 将表头和行数据写入 .xlsx 文件（覆盖已有目标文件，调用方负责唯一命名）。
     */
    public static void write(Path target, List<String> headers, List<List<String>> rows) throws IOException {
        Files.write(target, toBytes(headers, rows));
    }

    public static byte[] toBytes(List<String> headers, List<List<String>> rows) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            putEntry(zip, "[Content_Types].xml", CONTENT_TYPES);
            putEntry(zip, "_rels/.rels", ROOT_RELS);
            putEntry(zip, "xl/workbook.xml", WORKBOOK);
            putEntry(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS);
            putEntry(zip, "xl/styles.xml", STYLES);
            putEntry(zip, "xl/worksheets/sheet1.xml", buildWorksheet(headers, rows));
            zip.finish();
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("生成 Excel 失败: " + e.getMessage(), e);
        }
    }

    static String buildWorksheet(List<String> headers, List<List<String>> rows) {
        int columnCount = headers == null ? 0 : headers.size();
        if (rows != null) {
            for (List<String> row : rows) {
                if (row != null) {
                    columnCount = Math.max(columnCount, row.size());
                }
            }
        }
        int rowCount = 1 + (rows == null ? 0 : rows.size());
        String lastColumn = columnName(Math.max(columnCount, 1));

        StringBuilder xml = new StringBuilder(4096);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        xml.append("<dimension ref=\"A1:").append(lastColumn).append(rowCount).append("\"/>");
        xml.append("<sheetViews><sheetView tabSelected=\"1\" workbookViewId=\"0\">");
        xml.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>");
        xml.append("</sheetView></sheetViews>");

        appendColumns(xml, headers, rows, columnCount);
        xml.append("<sheetData>");
        appendRow(xml, 1, headers == null ? List.of() : headers, 1, true);
        if (rows != null) {
            for (int i = 0; i < rows.size(); i++) {
                appendRow(xml, i + 2, rows.get(i), 2, false);
            }
        }
        xml.append("</sheetData></worksheet>");
        return xml.toString();
    }

    private static void appendColumns(StringBuilder xml, List<String> headers,
                                      List<List<String>> rows, int columnCount) {
        if (columnCount <= 0) {
            return;
        }
        int[] widths = new int[columnCount];
        for (int i = 0; i < columnCount; i++) {
            widths[i] = MIN_COLUMN_WIDTH;
        }
        if (headers != null) {
            for (int i = 0; i < headers.size() && i < columnCount; i++) {
                widths[i] = Math.max(widths[i], displayWidth(headers.get(i)) + 2);
            }
        }
        if (rows != null) {
            int sample = Math.min(rows.size(), WIDTH_SAMPLE_ROWS);
            for (int r = 0; r < sample; r++) {
                List<String> row = rows.get(r);
                if (row == null) {
                    continue;
                }
                for (int c = 0; c < row.size() && c < columnCount; c++) {
                    widths[c] = Math.max(widths[c], displayWidth(row.get(c)) + 2);
                }
            }
        }
        xml.append("<cols>");
        for (int i = 0; i < columnCount; i++) {
            int width = Math.min(MAX_COLUMN_WIDTH, Math.max(MIN_COLUMN_WIDTH, widths[i]));
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
                    .append("\" width=\"").append(width).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols>");
    }

    private static void appendRow(StringBuilder xml, int rowNumber, List<String> cells, int styleIndex, boolean header) {
        xml.append("<row r=\"").append(rowNumber).append('"');
        if (header) {
            xml.append(" ht=\"24\" customHeight=\"1\"");
        }
        xml.append('>');
        if (cells != null) {
            for (int c = 0; c < cells.size(); c++) {
                String ref = columnName(c + 1) + rowNumber;
                xml.append("<c r=\"").append(ref).append("\" s=\"").append(styleIndex)
                        .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escapeXml(cells.get(c)))
                        .append("</t></is></c>");
            }
        }
        xml.append("</row>");
    }

    /**
     * 1 基列序号转 Excel 列名：1 -> A，27 -> AA。
     */
    static String columnName(int index) {
        if (index <= 0) {
            throw new IllegalArgumentException("列序号必须大于 0");
        }
        StringBuilder name = new StringBuilder();
        int value = index;
        while (value > 0) {
            value--;
            name.insert(0, (char) ('A' + value % 26));
            value /= 26;
        }
        return name.toString();
    }

    /**
     * 估算显示宽度：非 ASCII 字符按 2 个宽度计算，多行文本取最长一行。
     */
    static int displayWidth(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        int max = 0;
        int current = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\n') {
                max = Math.max(max, current);
                current = 0;
                continue;
            }
            if (c == '\r') {
                continue;
            }
            current += c > 127 ? 2 : 1;
            if (current > MAX_COLUMN_WIDTH) {
                break;
            }
        }
        return Math.min(MAX_COLUMN_WIDTH, Math.max(max, current));
    }

    /**
     * 过滤 XML 1.0 不允许的控制字符并截断到 Excel 单元格上限。
     */
    static String sanitizeCellText(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder cleaned = new StringBuilder(Math.min(value.length(), MAX_CELL_CHARS));
        for (int i = 0; i < value.length() && cleaned.length() < MAX_CELL_CHARS; i++) {
            char c = value.charAt(i);
            if (c == '\t' || c == '\n' || c == '\r'
                    || (c >= 0x20 && c <= 0xD7FF)
                    || (c >= 0xE000 && c <= 0xFFFD)) {
                cleaned.append(c);
            }
        }
        return cleaned.toString();
    }

    /**
     * XML 转义，用于文本节点和属性值。
     */
    public static String escapeXml(String value) {
        String text = sanitizeCellText(value);
        StringBuilder escaped = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&apos;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    private static void putEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}