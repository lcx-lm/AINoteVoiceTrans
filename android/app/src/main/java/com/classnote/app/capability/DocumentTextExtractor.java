package com.classnote.app.capability;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import javax.xml.parsers.SAXParserFactory;

/**
 * 文档导入正文提取（纯 Java 逻辑，可在 JVM 单测中直接验证）：
 * - txt / md / csv / json / rtf：自动识别 UTF-8、UTF-16 BOM 与 GB18030(GBK) 中文编码；
 * - docx：解压读取 word/document.xml，按段落/换行/制表符还原纯文本；
 * - pdf：使用 PDFBox-Android 提取文字；加密或扫描版给出明确中文提示；
 * - 统一限制文件大小与入库正文字符数，解析失败抛出带中文提示的 DocumentImportException。
 */
public final class DocumentTextExtractor {

    /** 单个文档最大 20MB，避免复制与解析占用过多内存。 */
    public static final long MAX_FILE_BYTES = 20L * 1024L * 1024L;
    /** 正文最多保留 60000 字（与云端任务文本上限一致）。 */
    public static final int MAX_TEXT_CHARS = 60_000;

    private static final String[] TEXT_EXTENSIONS = {
            ".txt", ".md", ".markdown", ".csv", ".json", ".rtf"
    };

    private DocumentTextExtractor() {
    }

    /** 导入失败时携带可直接展示给用户的中文原因。 */
    public static class DocumentImportException extends Exception {
        public DocumentImportException(String message) {
            super(message);
        }

        public DocumentImportException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 按扩展名/MIME 提取文档正文。
     *
     * @param file 已复制到应用私有目录的文档
     * @param ext  小写扩展名（含点，如 .pdf）
     * @param mime 系统返回的 MIME，可为空
     */
    public static String extractText(File file, String ext, String mime)
            throws DocumentImportException {
        if (file == null || !file.isFile()) {
            throw new DocumentImportException("文档文件不存在或已被移除");
        }
        if (file.length() <= 0L) {
            throw new DocumentImportException("文档内容为空");
        }
        if (file.length() > MAX_FILE_BYTES) {
            throw new DocumentImportException("文档超过 20MB 大小限制，请选择较小的文件");
        }
        String extension = ext == null ? "" : ext.trim().toLowerCase(Locale.US);
        String mimeType = mime == null ? "" : mime.trim().toLowerCase(Locale.US);
        if (".docx".equals(extension) || mimeType.contains("wordprocessingml")) {
            return extractDocx(file);
        }
        if (".pdf".equals(extension) || mimeType.contains("pdf")) {
            return extractPdf(file);
        }
        if (".doc".equals(extension) || mimeType.contains("msword")) {
            throw new DocumentImportException("暂不支持旧版 .doc 格式，请另存为 .docx 或 PDF 后重试");
        }
        if (isTextDocument(extension, mimeType)) {
            return readTextFile(file);
        }
        throw new DocumentImportException("暂不支持该文档格式，请选择 TXT、Markdown、DOCX 或 PDF 文件");
    }

    public static boolean isTextDocument(String ext, String mime) {
        String extension = ext == null ? "" : ext.trim().toLowerCase(Locale.US);
        for (String item : TEXT_EXTENSIONS) {
            if (item.equals(extension)) {
                return true;
            }
        }
        String mimeType = mime == null ? "" : mime.trim().toLowerCase(Locale.US);
        return mimeType.startsWith("text/");
    }

    /** 读取文本文件并按 UTF-8 / UTF-16 BOM / GB18030 自动识别编码，限制最大字符数。 */
    public static String readTextFile(File file) throws DocumentImportException {
        byte[] bytes;
        try (InputStream in = new FileInputStream(file)) {
            bytes = readAllLimited(in, MAX_FILE_BYTES);
        } catch (IOException e) {
            throw new DocumentImportException("无法读取文档内容，请检查文件是否损坏或被占用", e);
        }
        String decoded = decodeBytes(bytes);
        String normalized = normalizeExtractedText(decoded);
        if (normalized.isEmpty()) {
            throw new DocumentImportException("文档内容为空");
        }
        return limitText(normalized);
    }

    /**
     * 解码文本字节：优先 BOM，其次严格 UTF-8，再尝试严格 GB18030（GBK 超集），
     * 都失败时用 GB18030 容错解码（避免中文乱码）。
     */
    public static String decodeBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        int offset = 0;
        Charset charset = null;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            charset = StandardCharsets.UTF_8;
            offset = 3;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            charset = StandardCharsets.UTF_16LE;
            offset = 2;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            charset = StandardCharsets.UTF_16BE;
            offset = 2;
        }
        if (charset != null) {
            return new String(bytes, offset, bytes.length - offset, charset);
        }
        String utf8 = decodeStrict(bytes, StandardCharsets.UTF_8);
        if (utf8 != null) {
            return utf8;
        }
        String gb18030 = decodeStrict(bytes, Charset.forName("GB18030"));
        if (gb18030 != null) {
            return gb18030;
        }
        // 无法严格解码时按 GB18030 容错，保留可读中文
        return new String(bytes, Charset.forName("GB18030"));
    }

    private static String decodeStrict(byte[] bytes, Charset charset) {
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    // ---------------- DOCX ----------------

    private static String extractDocx(File file) throws DocumentImportException {
        if (hasOleHeader(file)) {
            throw new DocumentImportException("文档已加密或为旧版 Word 格式，请解除密码保护并另存为 .docx 后重试");
        }
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null) {
                throw new DocumentImportException("无法解析 Word 文档：缺少正文内容（文件可能已损坏或加密）");
            }
            String raw;
            try (InputStream in = new BufferedInputStream(zip.getInputStream(entry))) {
                raw = parseWordDocumentXml(in);
            }
            String normalized = normalizeExtractedText(raw);
            if (normalized.isEmpty()) {
                throw new DocumentImportException("Word 文档中没有可提取的文字");
            }
            return limitText(normalized);
        } catch (DocumentImportException e) {
            throw e;
        } catch (ZipException e) {
            throw new DocumentImportException("无法解析 Word 文档（文件可能已加密或损坏）", e);
        } catch (IOException e) {
            throw new DocumentImportException("读取 Word 文档失败，请检查文件是否损坏", e);
        } catch (RuntimeException e) {
            throw new DocumentImportException("无法解析 Word 文档（文件可能已损坏）", e);
        }
    }

    /** 解析 word/document.xml：提取 w:t 文本，段落换行、制表 tab、软换行换行。 */
    static String parseWordDocumentXml(InputStream in) throws IOException {
        final StringBuilder out = new StringBuilder();
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception ignored) {
            }
            try {
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            } catch (Exception ignored) {
            }
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setContentHandler(new DefaultHandler() {
                private boolean inText;

                private String localName(String name) {
                    if (name == null) {
                        return "";
                    }
                    int colon = name.indexOf(':');
                    return colon >= 0 ? name.substring(colon + 1) : name;
                }

                @Override
                public void startElement(String uri, String localName, String qName,
                                         Attributes attributes) {
                    String name = localName == null || localName.isEmpty()
                            ? localName(qName) : localName;
                    if ("t".equals(name)) {
                        inText = true;
                    } else if ("tab".equals(name)) {
                        out.append('\t');
                    } else if ("br".equals(name) || "cr".equals(name)) {
                        out.append('\n');
                    }
                }

                @Override
                public void endElement(String uri, String localName, String qName) {
                    String name = localName == null || localName.isEmpty()
                            ? localName(qName) : localName;
                    if ("t".equals(name)) {
                        inText = false;
                    } else if ("p".equals(name)) {
                        out.append('\n');
                    } else if ("tc".equals(name)) {
                        out.append('\t');
                    } else if ("tr".equals(name)) {
                        out.append('\n');
                    }
                }

                @Override
                public void characters(char[] ch, int start, int length) {
                    if (inText && out.length() < MAX_TEXT_CHARS * 2) {
                        out.append(ch, start, Math.min(length, MAX_TEXT_CHARS * 2 - out.length()));
                    }
                }
            });
            reader.parse(new InputSource(in));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Word XML 解析失败", e);
        }
        return out.toString();
    }

    // ---------------- PDF ----------------

    private static String extractPdf(File file) throws DocumentImportException {
        PDDocument document = null;
        try {
            document = PDDocument.load(file);
            if (document.isEncrypted()) {
                throw new DocumentImportException("PDF 已加密，无法提取文字，请先解除密码保护后重试");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String raw = stripper.getText(document);
            String normalized = normalizeExtractedText(raw);
            if (normalized.isEmpty()) {
                throw new DocumentImportException("PDF 中未提取到文字，可能是扫描版或图片型 PDF，暂不支持识别");
            }
            return limitText(normalized);
        } catch (InvalidPasswordException e) {
            throw new DocumentImportException("PDF 已加密，无法提取文字，请先解除密码保护后重试", e);
        } catch (DocumentImportException e) {
            throw e;
        } catch (IOException e) {
            throw new DocumentImportException("无法解析 PDF 文件（文件已损坏或格式不受支持）", e);
        } catch (RuntimeException e) {
            throw new DocumentImportException("无法解析 PDF 文件（文件已损坏或格式不受支持）", e);
        } catch (LinkageError e) {
            throw new DocumentImportException("无法解析 PDF 文件（解析组件不可用）", e);
        } finally {
            if (document != null) {
                try {
                    document.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    // ---------------- 公共工具 ----------------

    private static boolean hasOleHeader(File file) {
        byte[] header = new byte[8];
        try (InputStream in = new FileInputStream(file)) {
            int read = in.read(header);
            return read == 8
                    && (header[0] & 0xFF) == 0xD0 && (header[1] & 0xFF) == 0xCF
                    && (header[2] & 0xFF) == 0x11 && (header[3] & 0xFF) == 0xE0
                    && (header[4] & 0xFF) == 0xA1 && (header[5] & 0xFF) == 0xB1
                    && (header[6] & 0xFF) == 0x1A && (header[7] & 0xFF) == 0xE1;
        } catch (IOException e) {
            return false;
        }
    }

    private static byte[] readAllLimited(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        long total = 0L;
        int read;
        while ((read = in.read(buffer)) > 0) {
            total += read;
            if (total > limit) {
                throw new IOException("文档大小超过限制");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** 统一换行、去掉 BOM 与不可见控制字符，压缩多余空行。 */
    public static String normalizeExtractedText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\uFEFF", "")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\u00A0', ' ');
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20) {
                if (c == 0x7F) {
                    continue;
                }
                clean.append(c);
            }
        }
        String[] lines = clean.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        int blankCount = 0;
        for (String line : lines) {
            String trimmedEnd = line.replaceAll("[ \\t]+$", "");
            if (trimmedEnd.trim().isEmpty()) {
                blankCount++;
                if (blankCount > 1) {
                    continue;
                }
                out.append('\n');
            } else {
                blankCount = 0;
                out.append(trimmedEnd).append('\n');
            }
        }
        return out.toString().trim();
    }

    /** 超过最大字符数时截取并附中文提示。 */
    public static String limitText(String text) {
        if (text == null) {
            return "";
        }
        String value = text.trim();
        if (value.length() <= MAX_TEXT_CHARS) {
            return value;
        }
        return value.substring(0, MAX_TEXT_CHARS)
                + "\n\n（文档较长，已截取前 " + MAX_TEXT_CHARS + " 字用于展示与总结）";
    }
}
