package FTP.Client;

import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 零外部依赖的文档预览解析器：Markdown、CSV/TSV 以及 OOXML（docx/xlsx/pptx）。 */
final class PreviewParsers {
    private static final int MAX_ZIP_ENTRIES = 2000;
    private static final long MAX_ZIP_ENTRY_BYTES = 32L * 1024 * 1024;
    private static final long MAX_ZIP_TOTAL_BYTES = 64L * 1024 * 1024;
    static final int MAX_SHEET_ROWS = 5000;
    static final int MAX_SHEET_COLS = 200;

    static final class SheetData {
        final String name;
        final String[] headers;
        final List<String[]> rows;
        final boolean truncated;

        SheetData(String name, String[] headers, List<String[]> rows, boolean truncated) {
            this.name = name;
            this.headers = headers;
            this.rows = rows;
            this.truncated = truncated;
        }
    }

    static final class SlideData {
        final int index;
        final String title;
        final String html;
        final String notes;

        SlideData(int index, String title, String html, String notes) {
            this.index = index;
            this.title = title;
            this.html = html;
            this.notes = notes;
        }
    }

    private PreviewParsers() {}

    static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static final class MdHeading {
        final int level;
        final String text;
        final String anchor;
        final int lineIndex;
        MdHeading(int level, String text, String anchor, int lineIndex) {
            this.level = level;
            this.text = text;
            this.anchor = anchor;
            this.lineIndex = lineIndex;
        }
    }

    static String wrapDocumentHtml(String bodyHtml) {
        return wrapDocumentHtml(bodyHtml, "github", 14);
    }

    static String wrapDocumentHtml(String bodyHtml, String themeKey, int fontSizePx) {
        int fs = Math.max(9, fontSizePx);
        String key = themeKey == null ? "github" : themeKey.toLowerCase(Locale.ROOT);
        String fontFamily = "'Noto Sans CJK SC','Microsoft YaHei UI','Microsoft YaHei','PingFang SC',sans-serif";
        String headingFont = fontFamily;
        String bg = "#ffffff", fg = "#24292f", hFg = "#1f2328", hBorder = "#eeeeee";
        String quoteFg = "#59636e", quoteBg = "#f8f9fa", quoteBorder = "#dfe2e5";
        String codeBg = "#f3f4f4", preBg = "#f8f8f8", preBorder = "#e7eaed", codeFg = "#24292e";
        String thBg = "#f6f8fa", tdBorder = "#dfe2e5", hrColor = "#e7eaed", linkFg = "#0969da", mutedFg = "#777777";
        if ("newsprint".equals(key)) {
            fontFamily = "'Noto Serif CJK SC','Songti SC','Georgia',serif";
            headingFont = fontFamily;
            bg = "#f3f2ee"; fg = "#1f0909"; hFg = "#1f0909"; hBorder = "#dcd9ce";
            quoteFg = "#55504a"; quoteBg = "#eceae3"; quoteBorder = "#c8c3b8";
            codeBg = "#e8e6de"; preBg = "#eae8e0"; preBorder = "#d6d2c7"; codeFg = "#2b2520";
            thBg = "#e8e5dc"; tdBorder = "#d2cec2"; hrColor = "#c8c3b8"; linkFg = "#3f6a8a"; mutedFg = "#6e685f";
        } else if ("pixyll".equals(key)) {
            fontFamily = "'Noto Serif CJK SC','Georgia','Noto Sans CJK SC',serif";
            headingFont = "'Noto Sans CJK SC','Microsoft YaHei UI','PingFang SC',sans-serif";
            bg = "#ffffff"; fg = "#333333"; hFg = "#111111"; hBorder = "#e6e6e6";
            quoteFg = "#555555"; quoteBg = "#fafafa"; quoteBorder = "#333333";
            codeBg = "#f4f4f4"; preBg = "#f7f7f7"; preBorder = "#e1e1e1"; codeFg = "#222222";
            thBg = "#f2f2f2"; tdBorder = "#dddddd"; hrColor = "#dcdcdc"; linkFg = "#0070c0"; mutedFg = "#777777";
        } else if ("night".equals(key)) {
            bg = "#282c34"; fg = "#c8ced8"; hFg = "#e6e9ef"; hBorder = "#3a3f4b";
            quoteFg = "#9aa2b1"; quoteBg = "#2f343e"; quoteBorder = "#4b5263";
            codeBg = "#343a46"; preBg = "#21252b"; preBorder = "#3a3f4b"; codeFg = "#d4d9e3";
            thBg = "#323842"; tdBorder = "#3e4451"; hrColor = "#3e4451"; linkFg = "#61afef"; mutedFg = "#8a919e";
        }
        return "<!DOCTYPE html><html><head><meta charset='UTF-8'><style>"
                + "body { font-family: " + fontFamily + "; font-size: " + fs + "px; color: " + fg
                + "; background: " + bg + "; margin: 18px 34px 28px 34px; line-height: 1.72; }"
                + "h1 { font-family: " + headingFont + "; font-size: " + Math.round(fs * 1.75) + "px; color: " + hFg
                + "; border-bottom: 1px solid " + hBorder + "; padding-bottom: 6px; margin: 18px 0 12px 0; font-weight: bold; }"
                + "h2 { font-family: " + headingFont + "; font-size: " + Math.round(fs * 1.42) + "px; color: " + hFg
                + "; border-bottom: 1px solid " + hBorder + "; padding-bottom: 4px; margin: 18px 0 10px 0; font-weight: bold; }"
                + "h3 { font-family: " + headingFont + "; font-size: " + Math.round(fs * 1.2) + "px; color: " + hFg
                + "; margin: 15px 0 8px 0; font-weight: bold; }"
                + "h4, h5, h6 { font-family: " + headingFont + "; font-size: " + fs + "px; color: " + hFg
                + "; margin: 12px 0 6px 0; font-weight: bold; }"
                + "p { margin: 8px 0; }"
                + "ul, ol { margin: 6px 0 8px 22px; padding: 0; }"
                + "li { margin: 3px 0; }"
                + "blockquote { margin: 10px 0; padding: 6px 14px; border-left: 4px solid " + quoteBorder
                + "; color: " + quoteFg + "; background: " + quoteBg + "; }"
                + "code { font-family: 'Noto Sans Mono CJK SC','Microsoft YaHei UI','Noto Sans CJK SC',monospace;"
                + " background: " + codeBg + "; padding: 1px 4px; font-size: " + Math.max(9, fs - 1) + "px; color: " + codeFg + "; }"
                + "pre { font-family: 'Noto Sans Mono CJK SC','Microsoft YaHei UI','Noto Sans CJK SC',monospace;"
                + " background: " + preBg + "; border: 1px solid " + preBorder
                + "; padding: 10px 14px; font-size: " + Math.max(9, fs - 1) + "px; margin: 10px 0; color: " + codeFg + "; }"
                + "table { border-collapse: collapse; margin: 12px 0; width: 100%; }"
                + "th { background: " + thBg + "; color: " + hFg + "; border: 1px solid " + tdBorder
                + "; padding: 6px 10px; text-align: left; font-weight: bold; }"
                + "td { border: 1px solid " + tdBorder + "; padding: 6px 10px; vertical-align: top; }"
                + "hr { border: 0; border-top: 1px solid " + hrColor + "; margin: 16px 0; }"
                + ".hr { border-top: 1px solid " + hrColor + "; margin: 14px 0; font-size: 1px; }"
                + "a { color: " + linkFg + "; text-decoration: none; }"
                + ".link { color: " + linkFg + "; text-decoration: underline; }"
                + ".muted { color: " + mutedFg + "; }"
                + "</style></head><body>" + bodyHtml + "</body></html>";
    }

    /** 探测常见文本编码（UTF-8 BOM / 合法 UTF-8，否则回退 GBK）。 */
    static Charset detectCharset(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xEF && (bytes[1] & 0xff) == 0xBB && (bytes[2] & 0xff) == 0xBF) {
            return StandardCharsets.UTF_8;
        }
        int i = 0;
        int multibyte = 0;
        boolean validUtf8 = true;
        int limit = Math.min(bytes.length, 64 * 1024);
        while (i < limit) {
            int b = bytes[i] & 0xff;
            if (b < 0x80) {
                i++;
            } else if ((b & 0xE0) == 0xC0) {
                if (i + 1 >= limit) break;
                if ((bytes[i + 1] & 0xC0) != 0x80 || b < 0xC2) { validUtf8 = false; break; }
                multibyte++;
                i += 2;
            } else if ((b & 0xF0) == 0xE0) {
                if (i + 2 >= limit) break;
                if ((bytes[i + 1] & 0xC0) != 0x80 || (bytes[i + 2] & 0xC0) != 0x80) { validUtf8 = false; break; }
                multibyte++;
                i += 3;
            } else if ((b & 0xF8) == 0xF0) {
                if (i + 3 >= limit) break;
                if ((bytes[i + 1] & 0xC0) != 0x80 || (bytes[i + 2] & 0xC0) != 0x80 || (bytes[i + 3] & 0xC0) != 0x80) {
                    validUtf8 = false;
                    break;
                }
                multibyte++;
                i += 4;
            } else {
                validUtf8 = false;
                break;
            }
        }
        if (validUtf8 && (multibyte > 0 || limit == 0)) return StandardCharsets.UTF_8;
        if (validUtf8) return StandardCharsets.UTF_8;
        try {
            return Charset.forName("GBK");
        } catch (Exception e) {
            return StandardCharsets.ISO_8859_1;
        }
    }

    static String decodeText(byte[] bytes, Charset charset) {
        int offset = 0;
        if (StandardCharsets.UTF_8.equals(charset) && bytes.length >= 3
                && (bytes[0] & 0xff) == 0xEF && (bytes[1] & 0xff) == 0xBB && (bytes[2] & 0xff) == 0xBF) {
            offset = 3;
        }
        return new String(bytes, offset, bytes.length - offset, charset);
    }

    static String slugifyHeading(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        s = s.replaceAll("[`*_~]", "");
        s = s.replaceAll("[\\s]+", "-");
        s = s.replaceAll("[^a-z0-9\\u4e00-\\u9fff\\-_]", "");
        return s.isEmpty() ? "section" : s;
    }

    static List<MdHeading> extractMarkdownHeadings(String markdown) {
        List<MdHeading> list = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) return list;
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        Map<String, Integer> seen = new HashMap<>();
        boolean inCode = false;
        Pattern hp = Pattern.compile("^(#{1,6})\\s+(.*)$");
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inCode = !inCode;
                continue;
            }
            if (inCode) continue;
            Matcher hm = hp.matcher(trimmed);
            if (hm.matches()) {
                int level = hm.group(1).length();
                String text = hm.group(2).replaceAll("\\s+#+\\s*$", "").replaceAll("[`*_~]", "").trim();
                String base = slugifyHeading(text);
                int count = seen.getOrDefault(base, 0);
                seen.put(base, count + 1);
                String anchor = count == 0 ? base : base + "-" + count;
                list.add(new MdHeading(level, text, anchor, i));
            }
        }
        return list;
    }

    /** 将 Markdown 转为无脚本、无外链请求的 HTML（供 JEditorPane 渲染）。 */
    static String markdownToHtml(String markdown) {
        return markdownToHtml(markdown, "github", 14);
    }

    static String markdownToHtml(String markdown, String themeKey, int fontSizePx) {
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder();
        Map<String, Integer> seenAnchors = new HashMap<>();
        boolean inCode = false;
        boolean inUl = false;
        boolean inOl = false;
        boolean inQuote = false;
        StringBuilder codeBuf = new StringBuilder();

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();

            if (inCode) {
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    out.append("<pre>").append(escapeHtml(codeBuf.toString())).append("</pre>\n");
                    codeBuf.setLength(0);
                    inCode = false;
                } else {
                    codeBuf.append(line).append('\n');
                }
                continue;
            }

            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                inQuote = closeTag(out, inQuote, "</blockquote>");
                inCode = true;
                continue;
            }

            // 表格检测：当前行含 | 且下一行为分隔行 | --- | --- |
            if (trimmed.contains("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                inQuote = closeTag(out, inQuote, "</blockquote>");
                String[] headers = splitPipeRow(line);
                out.append("<table><thead><tr>");
                for (String h : headers) out.append("<th>").append(renderInline(h)).append("</th>");
                out.append("</tr></thead><tbody>");
                i += 2;
                while (i < lines.length && lines[i].trim().contains("|") && !lines[i].trim().isEmpty()) {
                    String[] cells = splitPipeRow(lines[i]);
                    out.append("<tr>");
                    for (int c = 0; c < headers.length; c++) {
                        String val = c < cells.length ? cells[c] : "";
                        out.append("<td>").append(renderInline(val)).append("</td>");
                    }
                    out.append("</tr>");
                    i++;
                }
                out.append("</tbody></table>\n");
                i--;
                continue;
            }

            if (trimmed.isEmpty()) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                inQuote = closeTag(out, inQuote, "</blockquote>");
                continue;
            }

            if (trimmed.matches("^([-*_])(?:\\s*\\1){2,}\\s*$")) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                inQuote = closeTag(out, inQuote, "</blockquote>");
                out.append("<div class='hr'>&nbsp;</div>\n");
                continue;
            }

            Matcher hm = Pattern.compile("^(#{1,6})\\s+(.*)$").matcher(trimmed);
            if (hm.matches()) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                inQuote = closeTag(out, inQuote, "</blockquote>");
                int level = hm.group(1).length();
                String text = hm.group(2).replaceAll("\\s+#+\\s*$", "");
                String plain = text.replaceAll("[`*_~]", "").trim();
                String base = slugifyHeading(plain);
                int count = seenAnchors.getOrDefault(base, 0);
                seenAnchors.put(base, count + 1);
                String anchor = count == 0 ? base : base + "-" + count;
                out.append("<a name='").append(escapeHtml(anchor)).append("'></a>")
                        .append("<h").append(level).append('>')
                        .append(renderInline(text)).append("</h").append(level).append(">\n");
                continue;
            }

            if (trimmed.startsWith(">")) {
                inUl = closeTag(out, inUl, "</ul>");
                inOl = closeTag(out, inOl, "</ol>");
                if (!inQuote) { out.append("<blockquote>"); inQuote = true; }
                String q = trimmed.length() > 1 && trimmed.charAt(1) == ' ' ? trimmed.substring(2) : trimmed.substring(1);
                out.append("<p>").append(renderInline(q)).append("</p>\n");
                continue;
            } else {
                inQuote = closeTag(out, inQuote, "</blockquote>");
            }

            Matcher ulm = Pattern.compile("^[-*+]\\s+(.*)$").matcher(trimmed);
            if (ulm.matches()) {
                inOl = closeTag(out, inOl, "</ol>");
                if (!inUl) { out.append("<ul>"); inUl = true; }
                String item = ulm.group(1);
                if (item.startsWith("[ ] ")) item = "&#9744; " + renderInline(item.substring(4));
                else if (item.startsWith("[x] ") || item.startsWith("[X] ")) item = "&#9745; " + renderInline(item.substring(4));
                else item = renderInline(item);
                out.append("<li>").append(item).append("</li>\n");
                continue;
            }

            Matcher olm = Pattern.compile("^\\d+\\.\\s+(.*)$").matcher(trimmed);
            if (olm.matches()) {
                inUl = closeTag(out, inUl, "</ul>");
                if (!inOl) { out.append("<ol>"); inOl = true; }
                out.append("<li>").append(renderInline(olm.group(1))).append("</li>\n");
                continue;
            }

            inUl = closeTag(out, inUl, "</ul>");
            inOl = closeTag(out, inOl, "</ol>");
            out.append("<p>").append(renderInline(trimmed)).append("</p>\n");
        }

        if (inCode) {
            out.append("<pre>").append(escapeHtml(codeBuf.toString())).append("</pre>\n");
        }
        closeTag(out, inUl, "</ul>");
        closeTag(out, inOl, "</ol>");
        closeTag(out, inQuote, "</blockquote>");
        return wrapDocumentHtml(out.toString(), themeKey, fontSizePx);
    }

    private static boolean closeTag(StringBuilder out, boolean open, String tag) {
        if (open) out.append(tag).append('\n');
        return false;
    }

    private static boolean isTableSeparator(String line) {
        String s = line.trim();
        if (!s.contains("-")) return false;
        return s.matches("^\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)+\\|?$");
    }

    private static String[] splitPipeRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) s = s.substring(1);
        if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
        String[] parts = s.split("\\|", -1);
        for (int i = 0; i < parts.length; i++) parts[i] = parts[i].trim();
        return parts;
    }

    private static String renderInline(String raw) {
        String s = escapeHtml(raw);
        // 行内代码占位保护，避免被后续正则误改
        List<String> codes = new ArrayList<>();
        Matcher cm = Pattern.compile("`([^`]+)`").matcher(s);
        StringBuffer cb = new StringBuffer();
        while (cm.find()) {
            codes.add("<code>" + cm.group(1) + "</code>");
            cm.appendReplacement(cb, "\u0000CODE" + (codes.size() - 1) + "\u0000");
        }
        cm.appendTail(cb);
        s = cb.toString();

        // 带链接的图片：[![alt](img)](link) -> 仅展示文本说明，避免出现双层方括号与外链
        s = s.replaceAll("\\[!\\[([^\\]]*)\\]\\([^)]*\\)\\]\\([^)]*\\)", "<span class='muted'>[图片: $1]</span>");
        // 图片：仅展示文本说明，不触发任何外部请求
        s = s.replaceAll("!\\[([^\\]]*)\\]\\([^)]*\\)", "<span class='muted'>[图片: $1]</span>");
        s = s.replace("<span class='muted'>[图片: ]</span>", "<span class='muted'>[图片]</span>");
        // 链接：保留内部 #anchor 跳转，外链仅作文本样式展示
        Matcher lm = Pattern.compile("\\[([^\\]]+)\\]\\(([^)]+)\\)").matcher(s);
        StringBuffer lb = new StringBuffer();
        while (lm.find()) {
            String label = lm.group(1);
            String target = lm.group(2).trim();
            if (target.startsWith("#") && target.length() > 1) {
                lm.appendReplacement(lb, Matcher.quoteReplacement("<a href='" + target + "'>" + label + "</a>"));
            } else {
                lm.appendReplacement(lb, Matcher.quoteReplacement("<span class='link'>" + label + "</span>"));
            }
        }
        lm.appendTail(lb);
        s = lb.toString();
        s = s.replaceAll("\\*\\*([^*]+)\\*\\*", "<b>$1</b>");
        s = s.replaceAll("__([^_]+)__", "<b>$1</b>");
        s = s.replaceAll("~~([^~]+)~~", "<strike>$1</strike>");
        s = s.replaceAll("\\*([^*]+)\\*", "<i>$1</i>");

        for (int i = 0; i < codes.size(); i++) {
            s = s.replace("\u0000CODE" + i + "\u0000", codes.get(i));
        }
        return s;
    }

    /** 解析 CSV/TSV 为表格数据。 */
    static SheetData parseDelimited(String text, char delimiter, String title) {
        List<String[]> all = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        boolean truncated = false;
        int maxCols = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == delimiter) {
                if (row.size() < MAX_SHEET_COLS) row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (row.size() < MAX_SHEET_COLS) row.add(cell.toString());
                cell.setLength(0);
                maxCols = Math.max(maxCols, row.size());
                all.add(row.toArray(new String[0]));
                row.clear();
                if (all.size() >= MAX_SHEET_ROWS + 1) {
                    truncated = true;
                    break;
                }
            } else {
                cell.append(c);
            }
        }
        if (!truncated && (cell.length() > 0 || !row.isEmpty())) {
            if (row.size() < MAX_SHEET_COLS) row.add(cell.toString());
            maxCols = Math.max(maxCols, row.size());
            all.add(row.toArray(new String[0]));
        }

        if (all.isEmpty()) {
            return new SheetData(title, new String[]{"A"}, Collections.emptyList(), false);
        }
        String[] headers = new String[Math.max(1, maxCols)];
        String[] first = all.get(0);
        for (int i = 0; i < headers.length; i++) {
            String h = i < first.length ? first[i].trim() : "";
            headers[i] = h.isEmpty() ? colName(i) : h;
        }
        List<String[]> rows = new ArrayList<>();
        for (int r = 1; r < all.size(); r++) {
            String[] src = all.get(r);
            String[] dst = new String[headers.length];
            for (int c = 0; c < headers.length; c++) dst[c] = c < src.length ? src[c] : "";
            rows.add(dst);
        }
        return new SheetData(title, headers, rows, truncated);
    }

    /** 解析 .docx 文档为只读 HTML。 */
    static String parseDocxToHtml(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            guardZip(zip);
            Document doc = readXml(zip, "word/document.xml");
            if (doc == null) throw new IOException("无法读取 DOCX 正文（缺少 word/document.xml）。");
            Map<String, String> styleNames = readDocxStyleNames(zip);
            Node body = firstChildLocal(doc.getDocumentElement(), "body");
            if (body == null) return wrapDocumentHtml("<p class='muted'>（文档内容为空）</p>");

            StringBuilder html = new StringBuilder();
            boolean inList = false;
            NodeList children = body.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node n = children.item(i);
                String local = localName(n);
                if ("p".equals(local)) {
                    String styleId = findDocxParagraphStyle(n);
                    String styleName = styleNames.getOrDefault(styleId, styleId == null ? "" : styleId);
                    boolean isList = hasDescendantLocal(n, "numPr");
                    String content = renderDocxParagraphRuns(n);
                    if (content.trim().isEmpty()) {
                        inList = closeTag(html, inList, "</ul>");
                        continue;
                    }
                    int headingLevel = detectHeadingLevel(styleName);
                    if (headingLevel > 0) {
                        inList = closeTag(html, inList, "</ul>");
                        html.append("<h").append(headingLevel).append('>').append(content)
                                .append("</h").append(headingLevel).append(">\n");
                    } else if (isList) {
                        if (!inList) { html.append("<ul>"); inList = true; }
                        html.append("<li>").append(content).append("</li>\n");
                    } else {
                        inList = closeTag(html, inList, "</ul>");
                        html.append("<p>").append(content).append("</p>\n");
                    }
                } else if ("tbl".equals(local)) {
                    inList = closeTag(html, inList, "</ul>");
                    html.append(renderDocxTable(n));
                }
            }
            closeTag(html, inList, "</ul>");
            if (html.length() == 0) html.append("<p class='muted'>（文档未包含可显示的文本）</p>");
            return wrapDocumentHtml(html.toString());
        }
    }

    private static Map<String, String> readDocxStyleNames(ZipFile zip) {
        Map<String, String> map = new HashMap<>();
        try {
            Document styles = readXml(zip, "word/styles.xml");
            if (styles == null) return map;
            NodeList list = styles.getElementsByTagNameNS("*", "style");
            for (int i = 0; i < list.getLength(); i++) {
                Element el = (Element) list.item(i);
                String id = attrLocal(el, "styleId");
                Node nameNode = firstChildLocal(el, "name");
                String name = nameNode != null ? attrLocal(nameNode, "val") : null;
                if (id != null && name != null) map.put(id, name);
            }
        } catch (Exception ignored) {}
        return map;
    }

    private static int detectHeadingLevel(String styleName) {
        if (styleName == null || styleName.isEmpty()) return 0;
        String lower = styleName.toLowerCase(Locale.ROOT).trim();
        if (lower.equals("title") || lower.equals("标题")) return 1;
        Matcher m = Pattern.compile("(?:heading|标题)\\s*([1-6])").matcher(lower);
        if (m.find()) return Integer.parseInt(m.group(1));
        return 0;
    }

    private static String findDocxParagraphStyle(Node p) {
        Node pPr = firstChildLocal(p, "pPr");
        if (pPr == null) return null;
        Node pStyle = firstChildLocal(pPr, "pStyle");
        return pStyle != null ? attrLocal(pStyle, "val") : null;
    }

    private static String renderDocxParagraphRuns(Node p) {
        StringBuilder sb = new StringBuilder();
        NodeList children = p.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            String local = localName(n);
            if ("r".equals(local)) {
                sb.append(renderDocxRun(n));
            } else if ("hyperlink".equals(local)) {
                StringBuilder linkText = new StringBuilder();
                NodeList hc = n.getChildNodes();
                for (int j = 0; j < hc.getLength(); j++) {
                    if ("r".equals(localName(hc.item(j)))) linkText.append(renderDocxRun(hc.item(j)));
                }
                sb.append("<span class='link'>").append(linkText).append("</span>");
            }
        }
        return sb.toString();
    }

    private static String renderDocxRun(Node r) {
        boolean bold = false, italic = false, underline = false;
        Node rPr = firstChildLocal(r, "rPr");
        if (rPr != null) {
            bold = hasEnabledFlag(rPr, "b");
            italic = hasEnabledFlag(rPr, "i");
            Node u = firstChildLocal(rPr, "u");
            if (u != null) {
                String val = attrLocal(u, "val");
                underline = val == null || !"none".equalsIgnoreCase(val);
            }
        }
        StringBuilder text = new StringBuilder();
        NodeList children = r.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node c = children.item(i);
            String local = localName(c);
            if ("t".equals(local)) {
                text.append(escapeHtml(c.getTextContent()));
            } else if ("tab".equals(local)) {
                text.append("&nbsp;&nbsp;&nbsp;&nbsp;");
            } else if ("br".equals(local) || "cr".equals(local)) {
                text.append("<br>");
            }
        }
        String result = text.toString();
        if (result.isEmpty()) return "";
        if (bold) result = "<b>" + result + "</b>";
        if (italic) result = "<i>" + result + "</i>";
        if (underline) result = "<u>" + result + "</u>";
        return result;
    }

    private static boolean hasEnabledFlag(Node rPr, String name) {
        Node flag = firstChildLocal(rPr, name);
        if (flag == null) return false;
        String val = attrLocal(flag, "val");
        return val == null || (!"0".equals(val) && !"false".equalsIgnoreCase(val));
    }

    private static String renderDocxTable(Node tbl) {
        StringBuilder sb = new StringBuilder("<table>");
        NodeList rows = tbl.getChildNodes();
        boolean firstRow = true;
        for (int i = 0; i < rows.getLength(); i++) {
            Node tr = rows.item(i);
            if (!"tr".equals(localName(tr))) continue;
            sb.append("<tr>");
            NodeList cells = tr.getChildNodes();
            String tag = firstRow ? "th" : "td";
            for (int j = 0; j < cells.getLength(); j++) {
                Node tc = cells.item(j);
                if (!"tc".equals(localName(tc))) continue;
                StringBuilder cellHtml = new StringBuilder();
                NodeList tcChildren = tc.getChildNodes();
                for (int k = 0; k < tcChildren.getLength(); k++) {
                    Node cn = tcChildren.item(k);
                    if ("p".equals(localName(cn))) {
                        String text = renderDocxParagraphRuns(cn);
                        if (cellHtml.length() > 0 && !text.isEmpty()) cellHtml.append("<br>");
                        cellHtml.append(text);
                    }
                }
                sb.append('<').append(tag).append('>').append(cellHtml).append("</").append(tag).append('>');
            }
            sb.append("</tr>\n");
            firstRow = false;
        }
        sb.append("</table>\n");
        return sb.toString();
    }

    /** 解析 .xlsx 工作簿为多个 SheetData。 */
    static List<SheetData> parseXlsx(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            guardZip(zip);
            List<String> sharedStrings = readSharedStrings(zip);
            Map<String, String> rels = readRelationships(zip, "xl/_rels/workbook.xml.rels");
            Document wb = readXml(zip, "xl/workbook.xml");
            if (wb == null) throw new IOException("无法读取 XLSX 工作簿（缺少 xl/workbook.xml）。");

            List<SheetData> result = new ArrayList<>();
            NodeList sheetNodes = wb.getElementsByTagNameNS("*", "sheet");
            for (int i = 0; i < sheetNodes.getLength(); i++) {
                Element sEl = (Element) sheetNodes.item(i);
                String name = attrLocal(sEl, "name");
                String rid = attrRelId(sEl);
                String target = rid != null ? rels.get(rid) : null;
                if (target == null) continue;
                String entryPath = resolveZipPath("xl", target);
                Document sheetDoc = readXml(zip, entryPath);
                if (sheetDoc == null) continue;
                result.add(parseWorksheet(name == null ? ("Sheet" + (i + 1)) : name, sheetDoc, sharedStrings));
            }
            if (result.isEmpty()) {
                result.add(new SheetData("Sheet1", new String[]{"A"}, Collections.emptyList(), false));
            }
            return result;
        }
    }

    private static List<String> readSharedStrings(ZipFile zip) throws Exception {
        List<String> list = new ArrayList<>();
        Document doc = readXml(zip, "xl/sharedStrings.xml");
        if (doc == null) return list;
        NodeList sis = doc.getElementsByTagNameNS("*", "si");
        for (int i = 0; i < sis.getLength(); i++) {
            list.add(collectTextLocal(sis.item(i), "t"));
        }
        return list;
    }

    private static SheetData parseWorksheet(String name, Document doc, List<String> shared) {
        Node sheetData = firstDescendantLocal(doc.getDocumentElement(), "sheetData");
        if (sheetData == null) {
            return new SheetData(name, new String[]{"A"}, Collections.emptyList(), false);
        }
        List<Map<Integer, String>> rowMaps = new ArrayList<>();
        int maxCol = 0;
        boolean truncated = false;
        NodeList rowNodes = sheetData.getChildNodes();
        for (int i = 0; i < rowNodes.getLength(); i++) {
            Node rNode = rowNodes.item(i);
            if (!"row".equals(localName(rNode))) continue;
            if (rowMaps.size() >= MAX_SHEET_ROWS) {
                truncated = true;
                break;
            }
            Map<Integer, String> rowMap = new HashMap<>();
            NodeList cellNodes = rNode.getChildNodes();
            int nextCol = 0;
            for (int j = 0; j < cellNodes.getLength(); j++) {
                Node cNode = cellNodes.item(j);
                if (!"c".equals(localName(cNode))) continue;
                String ref = attrLocal(cNode, "r");
                int col = ref != null ? parseColIndex(ref) : nextCol;
                nextCol = col + 1;
                if (col >= MAX_SHEET_COLS) {
                    truncated = true;
                    continue;
                }
                String type = attrLocal(cNode, "t");
                String val = readCellValue(cNode, type, shared);
                rowMap.put(col, val);
                if (col + 1 > maxCol) maxCol = col + 1;
            }
            rowMaps.add(rowMap);
        }

        int colCount = Math.max(1, maxCol);
        String[] headers = new String[colCount];
        for (int c = 0; c < colCount; c++) headers[c] = colName(c);
        List<String[]> rows = new ArrayList<>(rowMaps.size());
        for (Map<Integer, String> rm : rowMaps) {
            String[] row = new String[colCount];
            for (int c = 0; c < colCount; c++) row[c] = rm.getOrDefault(c, "");
            rows.add(row);
        }
        return new SheetData(name, headers, rows, truncated);
    }

    private static String readCellValue(Node cNode, String type, List<String> shared) {
        if ("inlineStr".equals(type)) {
            return collectTextLocal(cNode, "t");
        }
        Node vNode = firstChildLocal(cNode, "v");
        if (vNode == null) return "";
        String raw = vNode.getTextContent();
        if ("s".equals(type)) {
            try {
                int idx = Integer.parseInt(raw.trim());
                return (idx >= 0 && idx < shared.size()) ? shared.get(idx) : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        if ("b".equals(type)) {
            return "1".equals(raw.trim()) ? "TRUE" : "FALSE";
        }
        return raw;
    }

    private static int parseColIndex(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') col = col * 26 + (c - 'A' + 1);
            else if (c >= 'a' && c <= 'z') col = col * 26 + (c - 'a' + 1);
            else break;
        }
        return Math.max(0, col - 1);
    }

    private static String colName(int idx) {
        StringBuilder sb = new StringBuilder();
        int n = idx + 1;
        while (n > 0) {
            int r = (n - 1) % 26;
            sb.insert(0, (char) ('A' + r));
            n = (n - 1) / 26;
        }
        return sb.toString();
    }

    /** 解析 .pptx 幻灯片为按播放顺序排列的 SlideData 列表。 */
    static List<SlideData> parsePptx(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            guardZip(zip);
            Map<String, String> rels = readRelationships(zip, "ppt/_rels/presentation.xml.rels");
            Document pres = readXml(zip, "ppt/presentation.xml");
            if (pres == null) throw new IOException("无法读取 PPTX 演示文稿（缺少 ppt/presentation.xml）。");

            List<SlideData> slides = new ArrayList<>();
            NodeList idList = pres.getElementsByTagNameNS("*", "sldId");
            for (int i = 0; i < idList.getLength(); i++) {
                Element sld = (Element) idList.item(i);
                String rid = attrRelId(sld);
                String target = rid != null ? rels.get(rid) : null;
                if (target == null) continue;
                String slidePath = resolveZipPath("ppt", target);
                Document slideDoc = readXml(zip, slidePath);
                if (slideDoc == null) continue;
                slides.add(parseSlide(zip, slidePath, i + 1, slideDoc));
            }
            if (slides.isEmpty()) {
                slides.add(new SlideData(1, "（空演示文稿）", wrapDocumentHtml("<p class='muted'>未检测到幻灯片内容。</p>"), ""));
            }
            return slides;
        }
    }

    private static SlideData parseSlide(ZipFile zip, String slidePath, int num, Document doc) {
        String title = "";
        StringBuilder body = new StringBuilder();
        Node spTree = firstDescendantLocal(doc.getDocumentElement(), "spTree");
        if (spTree != null) {
            NodeList children = spTree.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node n = children.item(i);
                String local = localName(n);
                if ("sp".equals(local)) {
                    boolean isTitle = isPptxTitleShape(n);
                    Node txBody = firstChildLocal(n, "txBody");
                    if (txBody == null) continue;
                    List<String> paras = extractDrawingParagraphs(txBody);
                    if (paras.isEmpty()) continue;
                    if (isTitle && title.isEmpty()) {
                        title = String.join(" ", paras);
                        body.append("<h1>").append(escapeHtml(title)).append("</h1>\n");
                    } else {
                        body.append("<ul>");
                        for (String p : paras) {
                            body.append("<li>").append(escapeHtml(p)).append("</li>\n");
                        }
                        body.append("</ul>\n");
                    }
                } else if ("graphicFrame".equals(local)) {
                    Node tbl = firstDescendantLocal(n, "tbl");
                    if (tbl != null) body.append(renderPptxTable(tbl));
                }
            }
        }
        if (title.isEmpty()) title = "第 " + num + " 页";
        if (body.length() == 0) {
            body.append("<p class='muted'>（本页无文本内容，可能仅包含图片或图形）</p>");
        }
        String notes = readSlideNotes(zip, slidePath);
        return new SlideData(num, title, wrapDocumentHtml(body.toString()), notes);
    }

    private static boolean isPptxTitleShape(Node sp) {
        Node ph = firstDescendantLocal(sp, "ph");
        if (ph == null) return false;
        String type = attrLocal(ph, "type");
        return "title".equals(type) || "ctrTitle".equals(type);
    }

    private static List<String> extractDrawingParagraphs(Node txBody) {
        List<String> paras = new ArrayList<>();
        NodeList children = txBody.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node p = children.item(i);
            if (!"p".equals(localName(p))) continue;
            String text = collectTextLocal(p, "t").trim();
            if (!text.isEmpty()) paras.add(text);
        }
        return paras;
    }

    private static String renderPptxTable(Node tbl) {
        StringBuilder sb = new StringBuilder("<table>");
        NodeList rows = tbl.getChildNodes();
        boolean first = true;
        for (int i = 0; i < rows.getLength(); i++) {
            Node tr = rows.item(i);
            if (!"tr".equals(localName(tr))) continue;
            String tag = first ? "th" : "td";
            sb.append("<tr>");
            NodeList cells = tr.getChildNodes();
            for (int j = 0; j < cells.getLength(); j++) {
                Node tc = cells.item(j);
                if (!"tc".equals(localName(tc))) continue;
                String text = collectTextLocal(tc, "t");
                sb.append('<').append(tag).append('>').append(escapeHtml(text)).append("</").append(tag).append('>');
            }
            sb.append("</tr>\n");
            first = false;
        }
        sb.append("</table>\n");
        return sb.toString();
    }

    private static String readSlideNotes(ZipFile zip, String slidePath) {
        try {
            int slash = slidePath.lastIndexOf('/');
            String dir = slidePath.substring(0, slash);
            String fileName = slidePath.substring(slash + 1);
            String relPath = dir + "/_rels/" + fileName + ".rels";
            Map<String, String> rels = readRelationships(zip, relPath);
            for (String target : rels.values()) {
                if (target.contains("notesSlide")) {
                    String notePath = resolveZipPath(dir, target);
                    Document noteDoc = readXml(zip, notePath);
                    if (noteDoc != null) {
                        NodeList paras = noteDoc.getElementsByTagNameNS("*", "p");
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < paras.getLength(); i++) {
                            String t = collectTextLocal(paras.item(i), "t").trim();
                            if (!t.isEmpty() && !t.matches("\\d+")) {
                                if (sb.length() > 0) sb.append('\n');
                                sb.append(t);
                            }
                        }
                        return sb.toString();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    /** 校验 ZIP 条目数量与解压体积，防范压缩炸弹。 */
    private static void guardZip(ZipFile zip) throws IOException {
        int count = 0;
        long total = 0;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (++count > MAX_ZIP_ENTRIES) {
                throw new IOException("文档内部条目过多，无法安全预览。");
            }
            long size = entry.getSize();
            if (size > MAX_ZIP_ENTRY_BYTES) {
                throw new IOException("文档内部条目过大，无法安全预览。");
            }
            if (size > 0) {
                total += size;
                if (total > MAX_ZIP_TOTAL_BYTES) {
                    throw new IOException("文档解压后体积超出预览上限，请使用“下载”保存到本地查看。");
                }
            }
        }
    }

    private static Document readXml(ZipFile zip, String entryName) throws Exception {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) return null;
        byte[] data = readEntryLimited(zip, entry);
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setExpandEntityReferences(false);
        DocumentBuilder builder = dbf.newDocumentBuilder();
        return builder.parse(new ByteArrayInputStream(data));
    }

    private static byte[] readEntryLimited(ZipFile zip, ZipEntry entry) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_ZIP_ENTRY_BYTES) {
                    throw new IOException("文档内部条目解压体积超出上限，无法安全预览。");
                }
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static Map<String, String> readRelationships(ZipFile zip, String relPath) throws Exception {
        Map<String, String> map = new HashMap<>();
        Document doc = readXml(zip, relPath);
        if (doc == null) return map;
        NodeList list = doc.getElementsByTagNameNS("*", "Relationship");
        for (int i = 0; i < list.getLength(); i++) {
            Element el = (Element) list.item(i);
            String id = el.getAttribute("Id");
            String target = el.getAttribute("Target");
            String mode = el.getAttribute("TargetMode");
            if (id != null && !id.isEmpty() && target != null && !"External".equalsIgnoreCase(mode)) {
                map.put(id, target);
            }
        }
        return map;
    }

    private static String resolveZipPath(String baseDir, String target) {
        String raw = target.startsWith("/") ? target.substring(1) : baseDir + "/" + target;
        Deque<String> stack = new ArrayDeque<>();
        for (String part : raw.split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) {
                if (!stack.isEmpty()) stack.removeLast();
            } else {
                stack.addLast(part);
            }
        }
        return String.join("/", stack);
    }

    private static String localName(Node n) {
        String l = n.getLocalName();
        return l != null ? l : n.getNodeName();
    }

    private static String attrLocal(Node n, String name) {
        NamedNodeMap attrs = n.getAttributes();
        if (attrs == null) return null;
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            if (name.equals(localName(a))) return a.getNodeValue();
        }
        return null;
    }

    private static String attrRelId(Element el) {
        String v = el.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
        if (v != null && !v.isEmpty()) return v;
        v = el.getAttribute("r:id");
        return (v != null && !v.isEmpty()) ? v : null;
    }

    private static Node firstChildLocal(Node parent, String name) {
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            Node n = list.item(i);
            if (name.equals(localName(n))) return n;
        }
        return null;
    }

    private static Node firstDescendantLocal(Node parent, String name) {
        if (parent instanceof Element) {
            NodeList list = ((Element) parent).getElementsByTagNameNS("*", name);
            if (list.getLength() > 0) return list.item(0);
        }
        return null;
    }

    private static boolean hasDescendantLocal(Node parent, String name) {
        return firstDescendantLocal(parent, name) != null;
    }

    private static String collectTextLocal(Node parent, String tagName) {
        if (!(parent instanceof Element)) return "";
        StringBuilder sb = new StringBuilder();
        NodeList list = ((Element) parent).getElementsByTagNameNS("*", tagName);
        for (int i = 0; i < list.getLength(); i++) {
            sb.append(list.item(i).getTextContent());
        }
        return sb.toString();
    }

    /** 提取 DOCX 正文为轻量可编辑文本（保留标题层级、加粗、列表与表格）。 */
    static String parseDocxToEditableText(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            guardZip(zip);
            Document doc = readXml(zip, "word/document.xml");
            if (doc == null) throw new IOException("无法读取 DOCX 正文（缺少 word/document.xml）。");
            Map<String, String> styleNames = readDocxStyleNames(zip);
            Node body = firstChildLocal(doc.getDocumentElement(), "body");
            if (body == null) return "";

            StringBuilder out = new StringBuilder();
            NodeList children = body.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node n = children.item(i);
                String local = localName(n);
                if ("p".equals(local)) {
                    String styleId = findDocxParagraphStyle(n);
                    String styleName = styleNames.getOrDefault(styleId, styleId == null ? "" : styleId);
                    int heading = detectHeadingLevel(styleName);
                    boolean isList = hasDescendantLocal(n, "numPr");
                    String text = extractDocxParagraphPlain(n, heading > 0);
                    if (text.trim().isEmpty()) {
                        continue;
                    }
                    if (out.length() > 0) out.append('\n');
                    if (heading > 0) {
                        for (int h = 0; h < heading; h++) out.append('#');
                        out.append(' ').append(text);
                    } else if (isList) {
                        out.append("- ").append(text);
                    } else {
                        out.append(text);
                    }
                    out.append('\n');
                } else if ("tbl".equals(local)) {
                    if (out.length() > 0) out.append('\n');
                    NodeList rows = n.getChildNodes();
                    boolean firstRow = true;
                    for (int r = 0; r < rows.getLength(); r++) {
                        Node tr = rows.item(r);
                        if (!"tr".equals(localName(tr))) continue;
                        List<String> cells = new ArrayList<>();
                        NodeList tcs = tr.getChildNodes();
                        for (int c = 0; c < tcs.getLength(); c++) {
                            Node tc = tcs.item(c);
                            if (!"tc".equals(localName(tc))) continue;
                            StringBuilder cb = new StringBuilder();
                            NodeList ps = tc.getChildNodes();
                            for (int p = 0; p < ps.getLength(); p++) {
                                if ("p".equals(localName(ps.item(p)))) {
                                    String t = extractDocxParagraphPlain(ps.item(p), firstRow);
                                    if (cb.length() > 0 && !t.isEmpty()) cb.append(" ");
                                    cb.append(t);
                                }
                            }
                            cells.add(cb.toString().replace("|", "\\|").trim());
                        }
                        if (!cells.isEmpty()) {
                            out.append("| ").append(String.join(" | ", cells)).append(" |\n");
                            if (firstRow) {
                                out.append('|');
                                for (int c = 0; c < cells.size(); c++) out.append(" --- |");
                                out.append('\n');
                                firstRow = false;
                            }
                        }
                    }
                }
            }
            return out.toString().trim();
        }
    }

    private static String extractDocxParagraphPlain(Node p, boolean skipBold) {
        StringBuilder sb = new StringBuilder();
        NodeList children = p.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            String local = localName(n);
            if ("r".equals(local)) {
                sb.append(extractDocxRunPlain(n, skipBold));
            } else if ("hyperlink".equals(local)) {
                NodeList hc = n.getChildNodes();
                for (int j = 0; j < hc.getLength(); j++) {
                    if ("r".equals(localName(hc.item(j)))) sb.append(extractDocxRunPlain(hc.item(j), skipBold));
                }
            }
        }
        return sb.toString();
    }

    private static String extractDocxRunPlain(Node r, boolean skipBold) {
        Node rPr = firstChildLocal(r, "rPr");
        boolean bold = !skipBold && rPr != null && hasEnabledFlag(rPr, "b");
        StringBuilder text = new StringBuilder();
        NodeList children = r.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node c = children.item(i);
            String local = localName(c);
            if ("t".equals(local)) text.append(c.getTextContent());
            else if ("tab".equals(local)) text.append('\t');
            else if ("br".equals(local) || "cr".equals(local)) text.append('\n');
        }
        String s = text.toString();
        if (s.isEmpty()) return "";
        return bold ? "**" + s + "**" : s;
    }

    /** 将编辑后的文本写回原始 DOCX 压缩包并生成新字节数组（保留其余样式与关系文件）。 */
    static byte[] rebuildDocxBytes(Path originalFile, String editedText) throws IOException {
        String[] lines = editedText.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder bodyXml = new StringBuilder();

        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.isEmpty()) continue;

            // 表格块
            if (trimmed.startsWith("|") && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
                List<String[]> rows = new ArrayList<>();
                rows.add(splitPipeRow(lines[i]));
                i += 2;
                while (i < lines.length && lines[i].trim().contains("|") && !lines[i].trim().isEmpty()) {
                    rows.add(splitPipeRow(lines[i]));
                    i++;
                }
                i--;
                bodyXml.append("<w:tbl><w:tblPr><w:tblBorders>")
                        .append("<w:top w:val=\"single\" w:sz=\"4\" w:color=\"B0BCC9\"/>")
                        .append("<w:left w:val=\"single\" w:sz=\"4\" w:color=\"B0BCC9\"/>")
                        .append("<w:bottom w:val=\"single\" w:sz=\"4\" w:color=\"B0BCC9\"/>")
                        .append("<w:right w:val=\"single\" w:sz=\"4\" w:color=\"B0BCC9\"/>")
                        .append("<w:insideH w:val=\"single\" w:sz=\"4\" w:color=\"D0D7DF\"/>")
                        .append("<w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"D0D7DF\"/>")
                        .append("</w:tblBorders></w:tblPr>");
                for (int r = 0; r < rows.size(); r++) {
                    bodyXml.append("<w:tr>");
                    for (String cell : rows.get(r)) {
                        String shd = r == 0 ? "<w:tcPr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F6F8FA\"/></w:tcPr>" : "";
                        bodyXml.append("<w:tc>").append(shd).append("<w:p>")
                                .append(buildDocxRunsXml(cell, r == 0)).append("</w:p></w:tc>");
                    }
                    bodyXml.append("</w:tr>");
                }
                bodyXml.append("</w:tbl>");
                continue;
            }

            Matcher hm = Pattern.compile("^(#{1,6})\\s+(.*)$").matcher(trimmed);
            if (hm.matches()) {
                int level = Math.min(3, hm.group(1).length());
                bodyXml.append("<w:p><w:pPr><w:pStyle w:val=\"Heading").append(level).append("\"/></w:pPr>")
                        .append(buildDocxRunsXml(hm.group(2), false)).append("</w:p>");
                continue;
            }

            Matcher ulm = Pattern.compile("^[-*+]\\s+(.*)$").matcher(trimmed);
            if (ulm.matches()) {
                bodyXml.append("<w:p><w:pPr><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"1\"/></w:numPr></w:pPr>")
                        .append(buildDocxRunsXml(ulm.group(1), false)).append("</w:p>");
                continue;
            }

            bodyXml.append("<w:p>").append(buildDocxRunsXml(lines[i], false)).append("</w:p>");
        }

        bodyXml.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>");

        String docXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>" + bodyXml + "</w:body></w:document>";

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipFile src = new ZipFile(originalFile.toFile());
             java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(baos)) {
            guardZip(src);
            Enumeration<? extends ZipEntry> entries = src.entries();
            boolean replaced = false;
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                out.putNextEntry(new ZipEntry(e.getName()));
                if ("word/document.xml".equals(e.getName())) {
                    out.write(docXml.getBytes(StandardCharsets.UTF_8));
                    replaced = true;
                } else {
                    try (InputStream in = src.getInputStream(e)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    }
                }
                out.closeEntry();
            }
            if (!replaced) {
                out.putNextEntry(new ZipEntry("word/document.xml"));
                out.write(docXml.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static String buildDocxRunsXml(String raw, boolean forceBold) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("\\*\\*([^*]+)\\*\\*").matcher(raw);
        int pos = 0;
        while (m.find()) {
            if (m.start() > pos) {
                sb.append(docxRunXml(raw.substring(pos, m.start()), forceBold));
            }
            sb.append(docxRunXml(m.group(1), true));
            pos = m.end();
        }
        if (pos < raw.length()) {
            sb.append(docxRunXml(raw.substring(pos), forceBold));
        }
        if (sb.length() == 0) {
            sb.append(docxRunXml("", forceBold));
        }
        return sb.toString();
    }

    private static String docxRunXml(String text, boolean bold) {
        String rpr = bold ? "<w:rPr><w:b/></w:rPr>" : "";
        return "<w:r>" + rpr + "<w:t xml:space=\"preserve\">" + escapeHtml(text) + "</w:t></w:r>";
    }
}
