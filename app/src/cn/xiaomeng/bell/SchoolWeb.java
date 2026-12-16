package cn.xiaomeng.bell;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

/** Read the school's student timetable without a WebView, scripts, subresources or redirects. */
final class SchoolWeb {
    private static final String PATH = "/report/reportJsp/showReport.jsp";
    private static final Pattern REPORT = Pattern.compile("(?i)(?:[a-z0-9_-]+/){0,12}xskb[.]rpx");
    private static final Pattern GB_CHARSET = Pattern.compile("(?i)\\bcharset\\s*=\\s*['\"]?gb(?:2312|k|18030)\\b");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final String TOO_LARGE = "课表网页过大或过于复杂，请改用学校导出的 .xls 文件。";
    private static final String EXPIRED = "学校没有返回课表，链接可能已过期。请重新复制课表链接或导入 .xls。";

    private SchoolWeb() {}

    private static URL checkLink(String raw) throws IOException {
        try {
            if (raw == null || raw.length() > 16384) throw new IllegalArgumentException();
            String link = raw.trim().replace("\\&", "&").replace("\\u0026", "&").replace("&amp;", "&");
            URI uri = new URI(link);
            String query = uri.getRawQuery();
            String host=uri.getHost();
            String path=uri.getRawPath();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host==null ||
                    !host.equalsIgnoreCase(uri.getRawAuthority()) || uri.getRawFragment()!=null ||
                    path==null || !path.equals(uri.normalize().getRawPath()) ||
                    !path.matches("/[a-zA-Z0-9/_~.-]+") || (query!=null && (query.contains(";") ||
                    query.contains("\\") || query.toLowerCase(Locale.ROOT).matches(".*%(0a|0d|00).*"))))
                throw new IllegalArgumentException();
            host=host.toLowerCase(Locale.ROOT);
            boolean school=host.endsWith(".edu.cn") || host.endsWith(".chaoxing.com") || host.equals("chaoxing.com");
            if (!PATH.equals(path)) {
                String route=path.toLowerCase(Locale.ROOT);
                if (school && route.matches(".*(?:timetable|course|schedule|kebiao|xskb|kbprint|kbcx|class-table).*"))
                    return uri.toURL();
                throw new IllegalArgumentException();
            }
            if (query==null || !(school || host.endsWith(".cn"))) throw new IllegalArgumentException();
            boolean report = false, student = false;
            for (String part : query.split("&")) {
                int eq = part.indexOf('=');
                if (eq < 0) eq = part.length();
                String key = URLDecoder.decode(part.substring(0, eq), "UTF-8");
                String value = eq == part.length() ? "" : URLDecoder.decode(part.substring(eq + 1), "UTF-8");
                if ("rpx".equalsIgnoreCase(key)) {
                    if (report || !"rpx".equals(key) || !REPORT.matcher(value).matches()) throw new IllegalArgumentException();
                    report = true;
                } else if ("v_type".equalsIgnoreCase(key)) {
                    if (student || !"v_type".equals(key) || !"xskb".equals(value)) throw new IllegalArgumentException();
                    student = true;
                }
            }
            if (report && student) return uri.toURL();
        } catch (Exception ignored) {
            // URI and network exception messages can include the full private link.
        }
        throw new IOException("请从学习通「我的课表」右上角点「下载」，复制完整 HTTPS 链接。若仍不支持，请选原始 .xls 或手动加课。");
    }

    static List<SchoolXls.Cell> fetch(String url) throws IOException {
        URL checked = checkLink(url);
        HttpsURLConnection connection = null;
        String page;
        byte[] workbook=null;
        try {
            long started = java.lang.System.nanoTime();
            connection = (HttpsURLConnection) checked.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "text/html, application/vnd.ms-excel");
            connection.setRequestProperty("Cache-Control", "no-store");
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (connection.getResponseCode() != 200) throw new PageError(EXPIRED);
            if (connection.getContentLengthLong() > MAX_BYTES) throw new PageError(TOO_LARGE);
            boolean gzip = "gzip".equalsIgnoreCase(connection.getContentEncoding());
            try (InputStream raw = connection.getInputStream();
                 InputStream body = gzip ? new GZIPInputStream(raw) : raw) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = body.read(buffer)) != -1) {
                    if (java.lang.System.nanoTime() - started > 25_000_000_000L) throw new SocketTimeoutException();
                    if (data.size() + read > MAX_BYTES) throw new PageError(TOO_LARGE);
                    data.write(buffer, 0, read);
                }
                String type = connection.getContentType();
                Charset encoding = type != null && GB_CHARSET.matcher(type).find()
                        ? Charset.forName("GB18030") : StandardCharsets.UTF_8;
                byte[] payload=data.toByteArray();
                if (payload.length>=8 && (payload[0]&255)==0xd0 && (payload[1]&255)==0xcf) {
                    workbook=payload;
                    page="";
                } else page=new String(payload,encoding);
            }
        } catch (PageError e) {
            throw new IOException(e.getMessage());
        } catch (SocketTimeoutException e) {
            throw new IOException("连接教务系统超时，请检查网络后重试。");
        } catch (SSLException e) {
            throw new IOException("无法验证学校网站的安全连接，请改用 .xls 文件。");
        } catch (IOException | RuntimeException e) {
            throw new IOException("暂时无法读取学校课表，请检查网络或改用 .xls 文件。");
        } finally {
            if (connection != null) connection.disconnect();
        }
        return workbook==null ? parse(page) : SchoolXls.read(workbook);
    }

    private static final class PageError extends IOException {
        PageError(String message) { super(message); }
    }

    private static final Pattern TAG = Pattern.compile("<(/?)([A-Za-z][A-Za-z0-9:_-]*)(?=[\\s/>])");
    private static final Pattern RAW_END = Pattern.compile("(?i)</(script|style|title|textarea)\\s*>");
    private static final Pattern SPAN = Pattern.compile("(?i)\\s(rowspan|colspan)\\s*=\\s*['\"]?\\s*(\\d+)");
    private static final Pattern ENTITY = Pattern.compile("&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,10});");

    // Walk only structural tags. Keep a separate grid for each table inside a layout table.
    static List<SchoolXls.Cell> parse(String html) throws IOException {
        if (html == null || html.isEmpty()) throw new IOException(EXPIRED);
        if (html.length() > MAX_BYTES) throw new IOException(TOO_LARGE);
        ArrayDeque<Table> stack = new ArrayDeque<>();
        Matcher tag = TAG.matcher(html);
        for (int pos = 0; pos < html.length();) {
            int open = html.indexOf('<', pos);
            if (open < 0) break;
            Table table = stack.peek();
            if (table != null && table.text != null && open > pos) table.text.append(html, pos, open);
            if (html.startsWith("<!--", open)) {
                int end = html.indexOf("-->", open + 4);
                if (end < 0) break;
                pos = end + 3;
                continue;
            }
            if (!tag.region(open, html.length()).lookingAt()) {
                if (table != null && table.text != null) table.text.append('<');
                pos = open + 1;
                continue;
            }
            boolean closing = !tag.group(1).isEmpty();
            String name = tag.group(2).toLowerCase(Locale.ROOT);
            pos = endOfTag(html, tag.end());
            if (!closing && ("script".equals(name) || "style".equals(name)
                    || "title".equals(name) || "textarea".equals(name))) {
                Matcher end = RAW_END.matcher(html).region(pos, html.length());
                do {
                    if (!end.find()) throw new IOException(EXPIRED);
                } while (!name.equalsIgnoreCase(end.group(1)));
                pos = end.end();
            } else if ("table".equals(name)) {
                if (!closing) {
                    if (stack.size() >= 32) throw new IOException(TOO_LARGE);
                    stack.push(new Table());
                } else if (table != null) {
                    stack.pop().finishCell();
                    if (table.periods && table.monday) return table.cells;
                }
            } else if (table != null) {
                if ("tr".equals(name)) {
                    table.finishCell();
                    if (!closing) table.newRow();
                } else if ("td".equals(name) || "th".equals(name)) {
                    table.finishCell();
                    if (!closing) table.newCell(html.substring(tag.end(), pos));
                } else if (!closing && "br".equals(name) && table.text != null) {
                    table.text.append('\n');
                }
            }
        }
        throw new IOException(EXPIRED);
    }

    private static int endOfTag(String html, int pos) throws IOException {
        char quote = 0;
        for (; pos < html.length(); pos++) {
            char c = html.charAt(pos);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') quote = c;
            else if (c == '>') return pos + 1;
        }
        throw new IOException(EXPIRED);
    }

    private static final class Table {
        final List<SchoolXls.Cell> cells = new ArrayList<>();
        final int[] occupiedUntil = new int[256];
        int row = -1, col, height, width;
        boolean periods, monday;
        StringBuilder text;

        void newRow() throws IOException {
            if (++row >= 2048) throw new IOException(TOO_LARGE);
            col = 0;
        }

        void newCell(String attrs) throws IOException {
            if (row < 0) newRow();
            if (cells.size() >= 16384) throw new IOException(TOO_LARGE);
            height = width = 1;
            Matcher span = SPAN.matcher(attrs);
            while (span.find()) {
                if (span.group(2).length() > 4) throw new IOException(TOO_LARGE);
                int n = Math.max(1, Integer.parseInt(span.group(2)));
                if ("rowspan".equalsIgnoreCase(span.group(1))) height = n;
                else width = n;
            }
            while (col < occupiedUntil.length && occupiedUntil[col] > row) col++;
            if (col + width > occupiedUntil.length || row + height > 2048) throw new IOException(TOO_LARGE);
            for (int i = col; i < col + width; i++) {
                if (occupiedUntil[i] > row) throw new IOException("课表网页的单元格重叠，请改用 .xls 文件。");
                occupiedUntil[i] = row + height;
            }
            text = new StringBuilder();
        }

        void finishCell() {
            if (text == null) return;
            String value = decode(text.toString()).replace("\r\n", "\n").replace('\r', '\n')
                    .replace('\u00a0', ' ').trim();
            cells.add(new SchoolXls.Cell(row, col, height, width, value));
            String header = value.replaceAll("[\\s　]+", "");
            periods |= header.contains("节次");
            monday |= header.contains("星期一") || header.equals("周一");
            col += width;
            text = null;
        }
    }

    private static String decode(String value) {
        if (value.indexOf('&') < 0) return value;
        Matcher entity = ENTITY.matcher(value);
        StringBuilder result = new StringBuilder();
        int pos = 0;
        while (entity.find()) {
            result.append(value, pos, entity.start());
            String code = entity.group(1);
            int n;
            switch (code) {
                case "nbsp": case "ensp": case "emsp": case "thinsp": n = ' '; break;
                case "amp": case "AMP": n = '&'; break;
                case "lt": case "LT": n = '<'; break;
                case "gt": case "GT": n = '>'; break;
                case "quot": case "QUOT": n = '"'; break;
                case "apos": n = '\''; break;
                case "ldquo": n = '“'; break;
                case "rdquo": n = '”'; break;
                case "ndash": n = '–'; break;
                case "mdash": n = '—'; break;
                case "middot": n = '·'; break;
                case "hellip": n = '…'; break;
                default:
                    if (code.startsWith("#x") || code.startsWith("#X")) n = Integer.parseInt(code.substring(2), 16);
                    else if (code.startsWith("#")) n = Integer.parseInt(code.substring(1));
                    else n = -1;
            }
            if (n > 0 && Character.isValidCodePoint(n) && !(n >= 0xd800 && n <= 0xdfff)) result.appendCodePoint(n);
            else result.append(entity.group());
            pos = entity.end();
        }
        return result.append(value, pos, value.length()).toString();
    }
}
