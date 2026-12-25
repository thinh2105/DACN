package dacn.data;

import dacn.model.Models.InventoryCountLine;
import dacn.service.StoreService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

public final class InventoryWorkbook {
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String DOCUMENT_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String SHEET_NAME = "Kiểm kê";
    private static final String WORKBOOK = "xl/workbook.xml";
    private static final int MAX_XML_BYTES = 12 * 1024 * 1024;
    private static final int MAX_ROWS = 20_000;

    private InventoryWorkbook() { }

    public record Entry(int row, String productId, int actual, String note) { }

    public static List<Entry> read(Path path) throws IOException {
        if (Files.size(path) > MAX_XML_BYTES) throw new IOException("Tệp Excel vượt quá 12 MB.");
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Element book = xml(zip, WORKBOOK);
            List<Element> sheets = children(child(book, "sheets"), "sheet");
            Element sheet = sheets.stream().filter(item -> SHEET_NAME.equalsIgnoreCase(item.getAttribute("name")))
                    .findFirst().orElseGet(() -> sheets.isEmpty() ? null : sheets.getFirst());
            if (sheet == null) throw new IOException("Tệp Excel không có trang tính.");
            String sheetId = sheet.getAttributeNS(DOCUMENT_REL, "id");
            if (sheetId.isEmpty()) sheetId = sheet.getAttributeNS("http://purl.oclc.org/ooxml/officeDocument/relationships", "id");
            final String id = sheetId;
            List<Element> relations = children(xml(zip, "xl/_rels/workbook.xml.rels"), "Relationship");
            Element sheetRelation = relations.stream().filter(rel -> rel.getAttribute("Id").equals(id)
                    && rel.getAttribute("Type").endsWith("/worksheet")).findFirst().orElse(null);
            if (sheetRelation == null) throw new IOException("Không tìm thấy nội dung trang tính.");
            List<String> strings = List.of();
            for (Element rel : relations) {
                if (rel.getAttribute("Type").endsWith("/sharedStrings")) {
                    strings = children(xml(zip, partPath(rel)), "si").stream().map(InventoryWorkbook::richText).toList();
                    break;
                }
            }
            return readRows(child(xml(zip, partPath(sheetRelation)), "sheetData"), strings);
        } catch (ZipException ex) {
            throw new IOException("Không mở được tệp Excel. Hãy lưu lại dưới dạng .xlsx.", ex);
        }
    }

    private static List<Entry> readRows(Element data, List<String> strings) throws IOException {
        List<Element> rows = children(data, "row");
        if (rows.size() > MAX_ROWS + 1) throw new IOException("Mỗi file Excel tối đa 20.000 dòng sản phẩm.");
        if (rows.isEmpty()) throw new IOException("Thiếu dòng tiêu đề trong trang kiểm kê.");
        Iterator<Element> remaining = rows.iterator();
        Map<String, Element> header = columns(remaining.next());
        String codeColumn = findColumn(header, strings, "Mã SP", "Mã sản phẩm");
        String countColumn = findColumn(header, strings, "Thực tế", "Số lượng thực tế");
        String noteColumn = findColumn(header, strings, "Ghi chú");
        if (codeColumn == null || countColumn == null)
            throw new IOException("Dòng tiêu đề cần có cột Mã SP và Thực tế. Hãy dùng file mẫu kiểm kê.");

        List<Entry> entries = new ArrayList<>();
        var codes = new HashSet<String>();
        int rowNumber = 1;
        while (remaining.hasNext()) {
            Element row = remaining.next();
            try {
                String number = row.getAttribute("r");
                rowNumber = number.isEmpty() ? rowNumber + 1 : Integer.parseInt(number);
                Map<String, Element> cells = columns(row);
                String amount = value(cells.get(countColumn), strings).strip();
                if (amount.isEmpty()) continue;
                String code = value(cells.get(codeColumn), strings).strip().toUpperCase(Locale.ROOT);
                if (!code.matches("[A-Z0-9_-]{2,30}")) throw new IOException("Mã SP không hợp lệ.");
                if (!codes.add(code)) throw new IOException("Mã " + code + " xuất hiện nhiều lần với số đếm.");
                String note = value(cells.get(noteColumn), strings).strip();
                if (note.length() > 200) throw new IOException("Ghi chú tối đa 200 ký tự.");
                entries.add(new Entry(rowNumber, code, quantity(amount), note));
            } catch (IOException | NumberFormatException ex) {
                throw new IOException("Dòng " + rowNumber + " · " + ex.getMessage(), ex);
            }
        }
        if (entries.isEmpty()) throw new IOException("Chưa có số đếm trong cột Thực tế. Nhập 0 cho mặt hàng đã đếm hết.");
        return List.copyOf(entries);
    }

    private static int quantity(String amount) throws IOException {
        try {
            if (amount.length() <= 32) {
                int result = new BigDecimal(amount).intValueExact();
                if (result >= 0 && result <= StoreService.MAX_STOCK) return result;
            }
        } catch (NumberFormatException | ArithmeticException ex) {
            // Non-numeric, fractional and overflowing values all receive the same field error.
        }
        throw new IOException("Thực tế phải là số nguyên từ 0 đến 1.000.000.");
    }

    private static Map<String, Element> columns(Element row) throws IOException {
        var columns = new LinkedHashMap<String, Element>();
        for (Element cell : children(row, "c")) {
            String reference = cell.getAttribute("r");
            int end = 0;
            while (end < reference.length() && reference.charAt(end) >= 'A' && reference.charAt(end) <= 'Z') end++;
            if (end == 0 || columns.putIfAbsent(reference.substring(0, end), cell) != null)
                throw new IOException("Vị trí ô Excel không hợp lệ.");
        }
        return columns;
    }

    private static String findColumn(Map<String, Element> cells, List<String> strings, String... names) throws IOException {
        String found = null;
        for (var cell : cells.entrySet()) {
            String label = value(cell.getValue(), strings).strip();
            for (String name : names) {
                if (!name.equalsIgnoreCase(label)) continue;
                if (found != null) throw new IOException("Có nhiều cột " + names[0] + " trong dòng tiêu đề.");
                found = cell.getKey();
            }
        }
        return found;
    }

    private static String value(Element cell, List<String> strings) throws IOException {
        if (cell == null) return "";
        if (child(cell, "f") != null) throw new IOException("Hãy dán giá trị vào ô " + cell.getAttribute("r") + " thay cho công thức.");
        Element data = child(cell, "v");
        String text = data == null ? "" : data.getTextContent();
        return switch (cell.getAttribute("t")) {
            case "inlineStr" -> richText(child(cell, "is"));
            case "s" -> {
                try { yield strings.get(Integer.parseInt(text)); }
                catch (IndexOutOfBoundsException | NumberFormatException ex) { throw new IOException("Ô văn bản Excel không hợp lệ.", ex); }
            }
            case "", "n", "str" -> text;
            default -> throw new IOException("Ô " + cell.getAttribute("r") + " cần chứa số hoặc văn bản.");
        };
    }

    private static String richText(Element value) {
        StringBuilder text = new StringBuilder();
        for (Element element : children(value, null)) {
            Element part = "r".equals(element.getLocalName()) ? child(element, "t") : element;
            if (part != null && "t".equals(part.getLocalName())) text.append(part.getTextContent());
        }
        return text.toString();
    }

    private static Element child(Element parent, String name) {
        if (parent != null) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && name.equals(element.getLocalName())) return element;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        if (parent != null) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && (name == null || name.equals(element.getLocalName()))) result.add(element);
            }
        }
        return result;
    }

    private static String partPath(Element relationship) throws IOException {
        try {
            URI base = URI.create("/" + WORKBOOK);
            URI resolved = base.resolve(relationship.getAttribute("Target"));
            String path = resolved.getPath();
            if (!"External".equalsIgnoreCase(relationship.getAttribute("TargetMode")) && !resolved.isAbsolute()
                    && resolved.getAuthority() == null && path != null && path.startsWith("/xl/"))
                return path.substring(1);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Đường dẫn bên trong tệp Excel không hợp lệ.", ex);
        }
        throw new IOException("Tệp Excel cần chứa dữ liệu trang tính trực tiếp.");
    }

    private static Element xml(ZipFile zip, String part) throws IOException {
        ZipEntry entry = zip.getEntry(part);
        if (entry == null) throw new IOException("Thiếu dữ liệu trang tính. Hãy lưu tệp theo định dạng .xlsx.");
        if (entry.getSize() > MAX_XML_BYTES) throw new IOException("Nội dung Excel vượt quá giới hạn cho phép.");
        try (var stream = zip.getInputStream(entry)) {
            byte[] bytes = stream.readNBytes(MAX_XML_BYTES + 1);
            if (bytes.length > MAX_XML_BYTES) throw new IOException("Nội dung Excel vượt quá giới hạn cho phép.");
            DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
        } catch (ParserConfigurationException | SAXException ex) {
            throw new IOException("Nội dung tệp Excel không hợp lệ.", ex);
        }
    }

    public static void writeTemplate(Path destination, List<InventoryCountLine> lines) throws IOException {
        if (lines.size() > MAX_ROWS) throw new IOException("Mỗi file Excel tối đa 20.000 dòng sản phẩm.");
        Path target = destination.toAbsolutePath();
        Path temporary = Files.createTempFile(target.getParent(), "kiem-ke-", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temporary), StandardCharsets.UTF_8)) {
                writePart(zip, "[Content_Types].xml", """
                        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                          <Default Extension="xml" ContentType="application/xml"/>
                          <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                          <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                          <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                        </Types>
                        """);
                writePart(zip, "_rels/.rels", """
                        <Relationships xmlns="%s">
                          <Relationship Id="rId1" Type="%s/officeDocument" Target="xl/workbook.xml"/>
                        </Relationships>
                        """.formatted(PACKAGE_REL, DOCUMENT_REL));
                writePart(zip, WORKBOOK, """
                        <workbook xmlns="%s" xmlns:r="%s">
                          <bookViews><workbookView/></bookViews>
                          <sheets><sheet name="%s" sheetId="1" r:id="rId1"/></sheets>
                        </workbook>
                        """.formatted(MAIN, DOCUMENT_REL, SHEET_NAME));
                writePart(zip, "xl/_rels/workbook.xml.rels", """
                        <Relationships xmlns="%s">
                          <Relationship Id="rId1" Type="%s/worksheet" Target="worksheets/sheet1.xml"/>
                          <Relationship Id="rId2" Type="%s/styles" Target="styles.xml"/>
                        </Relationships>
                        """.formatted(PACKAGE_REL, DOCUMENT_REL, DOCUMENT_REL));
                writePart(zip, "xl/styles.xml", STYLES);
                writePart(zip, "xl/worksheets/sheet1.xml", templateSheet(lines));
            }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String templateSheet(List<InventoryCountLine> lines) {
        int lastRow = Math.max(2, lines.size() + 1);
        StringBuilder sheet = new StringBuilder("""
                <worksheet xmlns="%s">
                  <dimension ref="A1:E%d"/>
                  <sheetViews><sheetView workbookViewId="0">
                    <pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>
                    <selection pane="bottomLeft" activeCell="D2" sqref="D2"/>
                  </sheetView></sheetViews>
                  <sheetFormatPr defaultRowHeight="19"/>
                  <cols>
                    <col min="1" max="1" width="17" style="2" customWidth="1"/>
                    <col min="2" max="2" width="53" customWidth="1"/>
                    <col min="3" max="3" width="14" customWidth="1"/>
                    <col min="4" max="4" width="16" style="3" customWidth="1"/>
                    <col min="5" max="5" width="40" style="3" customWidth="1"/>
                  </cols>
                  <sheetData>
                    <row r="1" ht="24" customHeight="1">
                """.formatted(MAIN, lastRow));
        addText(sheet, "A1", 1, "Mã SP");
        addText(sheet, "B1", 1, "Sản phẩm");
        addText(sheet, "C1", 1, "Đơn vị");
        addText(sheet, "D1", 1, "Thực tế");
        addText(sheet, "E1", 1, "Ghi chú");
        sheet.append("</row>");
        int row = 1;
        for (InventoryCountLine line : lines) {
            row++;
            sheet.append("<row r=\"").append(row).append("\">");
            addText(sheet, "A" + row, 2, line.productId());
            addText(sheet, "B" + row, 0, line.productName());
            addText(sheet, "C" + row, 0, line.unit());
            sheet.append("<c r=\"D").append(row).append("\" s=\"3\"/><c r=\"E").append(row).append("\" s=\"3\"/></row>");
        }
        return sheet.append("""
                  </sheetData>
                  <autoFilter ref="A1:E%d"/>
                  <dataValidations count="1">
                    <dataValidation type="whole" allowBlank="1" showInputMessage="1" showErrorMessage="1"
                      promptTitle="Số lượng thực tế" prompt="Nhập số vừa đếm. Hết hàng nhập 0. Chưa đếm để trống."
                      errorTitle="Kiểm tra số lượng" error="Nhập một số nguyên từ 0 đến 1.000.000." sqref="D2:D%d">
                      <formula1>0</formula1><formula2>%d</formula2>
                    </dataValidation>
                  </dataValidations>
                </worksheet>
                """.formatted(lastRow, lastRow, StoreService.MAX_STOCK)).toString();
    }

    private static void addText(StringBuilder sheet, String ref, int style, String text) {
        sheet.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                .append(text.replaceAll("[\\p{Cc}&&[^\\r\\n\\t]]", " ").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                .append("</t></is></c>");
    }

    private static void writePart(ZipOutputStream zip, String name, String contents) throws IOException {
        byte[] xml = contents.getBytes(StandardCharsets.UTF_8);
        if (xml.length > MAX_XML_BYTES) throw new IOException("Nội dung Excel vượt quá giới hạn cho phép.");
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml);
        zip.closeEntry();
    }

    private static final String STYLES = """
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <fonts count="2">
                <font><sz val="11"/><name val="Calibri"/></font>
                <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
              </fonts>
              <fills count="4">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF176653"/><bgColor indexed="64"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFE4F3EA"/><bgColor indexed="64"/></patternFill></fill>
              </fills>
              <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
              <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
              <cellXfs count="4">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
                <xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
                <xf numFmtId="0" fontId="0" fillId="3" borderId="0" xfId="0" applyFill="1"/>
              </cellXfs>
              <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
            </styleSheet>
            """;
}
