package com.ruoyi.expert.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import java.util.zip.ZipInputStream;
import javax.xml.stream.*;
import com.ruoyi.expert.domain.ServiceDocument;

/** Extract the main Word document in reading order, including paragraphs inside table cells. */
public final class ServiceDocumentComparison {
    private static final int BLOCK_LINES = 8_192;
    private static final int MAX_OUTPUT = 1500;
    private static final int BLOCK_CHARS = 512_000;
    private static final int MAX_DISPLAY_LINE = 4_096;
    private static final Set<String> TEXT = Set.of("docx", "txt", "md", "markdown");
    private static final Set<String> WORD_NAMESPACES = Set.of(
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main",
            "http://purl.oclc.org/ooxml/wordprocessingml/main");

    public record Line(String location, String text) {}
    public record Change(String kind, String location, String text) {}
    public record Result(String mode, List<Change> changes, int removed, int added, String notice) {}
    private static final class Cell { int row, col, paragraph; }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String previewType(String name) {
        return switch (extension(name)) {
            case "pdf" -> "application/pdf";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            default -> null;
        };
    }

    static Result compare(ServiceDocument left, ServiceDocument right, Function<ServiceDocument, byte[]> read) {
        if (!TEXT.contains(extension(left.fileName())) || !TEXT.contains(extension(right.fileName())))
            return new Result("FILES", List.of(), 0, 0, "");
        List<Change> displayed = new ArrayList<>();
        int removed = 0, added = 0, blocks = 0;
        Set<String> notices = new LinkedHashSet<>();
        try (var a = lines(left.fileName(), read.apply(left)); var b = lines(right.fileName(), read.apply(right))) {
            while (true) {
                var before = a.readBlock();
                var after = b.readBlock();
                if (before.isEmpty() && after.isEmpty())
                    break;
                var block = diff(before, after);
                removed += block.removed();
                added += block.added();
                blocks++;
                if (!block.notice().isEmpty())
                    notices.add(block.notice());
                int available = MAX_OUTPUT - displayed.size();
                displayed.addAll(block.changes().subList(0, Math.min(available, block.changes().size())));
            }
        } catch (XMLStreamException | IOException ex) {
            return new Result("FILES", List.of(), 0, 0, "无法解析文档正文，请下载两个版本核对。");
        }
        if (blocks > 1)
            notices.add("长文档已分段核对，跨段移动可能列为删除和新增。");
        if (removed + added > displayed.size())
            notices.add("仅展示前 " + displayed.size() + " 条变更，完整内容可下载。");
        return new Result("TEXT", displayed, removed, added, String.join("", notices));
    }

    /** Read the authenticated object in bounded blocks while retaining absolute paragraph and line locations. */
    interface Lines extends AutoCloseable {
        Line next() throws IOException, XMLStreamException;
        @Override void close() throws IOException, XMLStreamException;
        default List<Line> readBlock() throws IOException, XMLStreamException {
            List<Line> block = new ArrayList<>();
            int chars = 0;
            while (block.size() < BLOCK_LINES && chars < BLOCK_CHARS) {
                Line line = next();
                if (line == null)
                    break;
                block.add(line);
                chars += line.text().length();
            }
            return block;
        }
    }

    static Lines lines(String name, byte[] bytes) throws IOException, XMLStreamException {
        if (!"docx".equals(extension(name))) {
            var text = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(bytes),
                    StandardCharsets.UTF_8.newDecoder()));
            return new Lines() {
                int lineNo;
                public Line next() throws IOException {
                    String line = text.readLine();
                    if (line == null)
                        return null;
                    if (lineNo == 0 && line.startsWith("\uFEFF"))
                        line = line.substring(1);
                    return new Line("第 " + (++lineNo) + " 行", line);
                }
                public void close() throws IOException { text.close(); }
            };
        }
        var zip = new ZipInputStream(new ByteArrayInputStream(bytes));
        try {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if ("word/document.xml".equals(entry.getName()))
                    return new WordLines(zip);
            }
            throw new IOException("Missing main document");
        } catch (IOException | XMLStreamException | RuntimeException e) {
            zip.close();
            throw e;
        }
    }

    private static final class WordLines implements Lines {
        private final ZipInputStream zip;
        private final XMLStreamReader xml;
        private final Deque<Cell> tables = new ArrayDeque<>();
        private int bodyParagraph;

        WordLines(ZipInputStream zip) throws XMLStreamException {
            this.zip = zip;
            var factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            xml = factory.createXMLStreamReader(zip);
        }

        public Line next() throws XMLStreamException {
            StringBuilder paragraph = null;
            while (xml.hasNext()) {
                int event = xml.next();
                if (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT)
                    continue;
                if (xml.getNamespaceURI() == null || !WORD_NAMESPACES.contains(xml.getNamespaceURI()))
                    continue;
                String tag = xml.getLocalName();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (tag) {
                        case "tbl" -> tables.push(new Cell());
                        case "tr" -> { if (!tables.isEmpty()) { tables.peek().row++; tables.peek().col = 0; } }
                        case "tc" -> { if (!tables.isEmpty()) { tables.peek().col++; tables.peek().paragraph = 0; } }
                        case "p" -> paragraph = new StringBuilder();
                        case "t" -> { if (paragraph != null) paragraph.append(xml.getElementText()); }
                        case "br", "cr" -> { if (paragraph != null) paragraph.append('\n'); }
                        case "tab" -> { if (paragraph != null) paragraph.append('\t'); }
                        default -> { }
                    }
                } else if ("p".equals(tag) && paragraph != null) {
                    Cell cell = tables.peek();
                    String label = cell == null ? "正文第 " + (++bodyParagraph) + " 段"
                            : "表格第 " + cell.row + " 行 " + cell.col + " 列第 " + (++cell.paragraph) + " 段";
                    return new Line(label, paragraph.toString());
                } else if ("tbl".equals(tag) && !tables.isEmpty())
                    tables.pop();
            }
            return null;
        }
        public void close() throws IOException, XMLStreamException {
            try {
                xml.close();
            } finally {
                zip.close();
            }
        }
    }

    static Result diff(List<Line> a, List<Line> b) {
        int start = 0, endA = a.size(), endB = b.size();
        while (start < endA && start < endB && equal(a, start, b, start))
            start++;
        while (start < endA && start < endB && equal(a, endA - 1, b, endB - 1)) {
            endA--;
            endB--;
        }
        int n = endA - start, m = endB - start;
        List<Change> output = new ArrayList<>();
        int removed = 0, added = 0;
        // Exact longest common subsequence for ordinary edits. Bound memory on unrelated, large revisions.
        int[][] lcs = null;
        if (n > 0 && m > 0 && (long) (n+1)*(m+1) <= 2_000_000) {
            lcs = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--)
                for (int k = m - 1; k >= 0; k--)
                    lcs[i][k] = equal(a, start+i, b, start+k) ? 1 + lcs[i+1][k+1]
                            : Math.max(lcs[i+1][k], lcs[i][k+1]);
        }
        boolean coarse = lcs == null && n > 0 && m > 0;
        boolean clipped = false;
        for (int i = 0, k = 0; i < n || k < m;) {
            if (i < n && k < m && equal(a, start+i, b, start+k)) {
                i++;
                k++;
                continue;
            }
            boolean deletion = i < n && (k == m || lcs == null || lcs[i+1][k] >= lcs[i][k+1]);
            Line line = deletion ? a.get(start+i++) : b.get(start+k++);
            if (deletion) removed++; else added++;
            if (output.size() < MAX_OUTPUT) {
                String text = line.text();
                if (text.length() > MAX_DISPLAY_LINE) {
                    text = text.substring(0, MAX_DISPLAY_LINE) + "…";
                    clipped = true;
                }
                output.add(new Change(deletion ? "REMOVE" : "ADD", line.location(), text));
            }
        }
        String notice = coarse ? "两版改动范围较大，已按连续变更区段展示。" : "";
        if (clipped)
            notice += "过长的单行或段落仅展示开头，完整内容可下载。";
        return new Result("TEXT", output, removed, added, notice);
    }

    private static boolean equal(List<Line> a, int i, List<Line> b, int j) {
        return a.get(i).text().equals(b.get(j).text());
    }
}
