package cn.xiaomeng.bell;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.HttpsURLConnection;

/** Standalone, offline JVM tests. All URLs resolve to in-memory test connections. */
public final class WebTests {
    private static final String BASE = "https://demo.example.cn/report/reportJsp/showReport.jsp";
    private static final String QUERY = "rpx=example/pkgl/kbprint/xskb.rpx&v_type=xskb";
    private static final String LINK = BASE + "?" + QUERY;
    private static final String HEADER = "<tr><th>节&nbsp;次</th><th>星期一</th><th>星期二</th></tr>";
    private static final String GRID = "<TABLE><tr><td colSpan='3'>2026-2027 学年第 1 学期</td></tr>"
            + HEADER + "<tr rn=\"4\" style=\"height:15px;\"><td>1</td>"
            + "<td rowSpan=2 class=\"report1_1\" ><span >示例课程<br>东校区<br>示例老师【3-5,9-10,12-19<br>"
            + "周】<br>示例教室<br></span><BR /><span>课程 &amp; 实验&#10;星期&#x4E8C;</span></td>"
            + "<td>&nbsp;</td></tr><tr><td>2</td><td>另一门课</td></tr></TABLE>";
    private static final String HTML = "<!doctype html><!-- <table>" + HEADER + "</table> -->"
            + "<style>.a {content:'<table>';}</style><SCRIPT>if(1 < 2) s='<table>" + HEADER
            + "</table>';</SCRIPT><table><tr><td>布局</td><td>" + GRID + "</td></tr></table>";

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static void verify(List<SchoolXls.Cell> cells) {
        check(cells.size() == 9);
        SchoolXls.Cell title = cells.get(0), merged = cells.get(5), last = cells.get(8);
        check(title.row == 0 && title.col == 0 && title.colSpan == 3 && title.text.contains("学期"));
        check(merged.row == 2 && merged.col == 1 && merged.rowSpan == 2 && merged.colSpan == 1);
        check(merged.text.equals("示例课程\n东校区\n示例老师【3-5,9-10,12-19\n周】\n示例教室\n\n课程 & 实验\n星期二"));
        check(cells.get(6).text.isEmpty() && cells.get(6).col == 2);
        check(last.row == 3 && last.col == 2 && last.text.equals("另一门课"));
    }

    private interface Attempt { void run() throws IOException; }
    private static void rejected(Attempt action) {
        try {
            action.run();
            throw new AssertionError("unexpected success");
        } catch (IOException expected) {
            check(expected.getCause() == null);
            check(!expected.getMessage().contains("https") && !expected.getMessage().contains("private-marker"));
        }
    }

    private static int opens, closes, status = 200;
    private static boolean gzip;
    private static String type = "text/html; charset=UTF-8";
    private static byte[] bytes = HTML.getBytes(StandardCharsets.UTF_8);
    private static long length = -1;
    private static final class LocalConnection extends HttpsURLConnection {
        LocalConnection(URL url) { super(url); opens++; }
        public void disconnect() { closes++; }
        public boolean usingProxy() { return false; }
        public void connect() {}
        public String getCipherSuite() { return ""; }
        public Certificate[] getLocalCertificates() { return null; }
        public Certificate[] getServerCertificates() { return null; }
        public int getResponseCode() throws IOException {
            check(!getInstanceFollowRedirects() && !getUseCaches() && "GET".equals(getRequestMethod()));
            check(getReadTimeout() > 0 && getConnectTimeout() > 0);
            check(url.toString().startsWith(BASE + "?") || url.getHost().equals("demo.edu.cn") || url.getHost().equals("demo.chaoxing.com"));
            if (url.getQuery()!=null) check(!url.getQuery().contains("amp;") && !url.getQuery().contains("\\"));
            if (status == 0) throw new IOException("private-marker");
            if (status == -1) throw new SocketTimeoutException("private-marker");
            return status;
        }
        public String getContentType() { return type; }
        public String getContentEncoding() { return gzip ? "gzip" : null; }
        public long getContentLengthLong() { return length; }
        public InputStream getInputStream() {
            check(status == 200 && length == -1);
            return new ByteArrayInputStream(bytes);
        }
    }

    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> new URLStreamHandler() {
            protected URLConnection openConnection(URL url) {
                check("https".equals(protocol));
                return new LocalConnection(url);
            }
        });
        verify(SchoolWeb.parse(HTML));
        List<SchoolXls.Cell> cells = SchoolWeb.parse("<table>" + HEADER
                + "<tr><td ROWSPAN=\"2\" colspan=2><span title='1>0'>空白</span></td><td>甲</td>"
                + "<tr><td>&lt;示例&gt; &quot;x&quot; &apos;y&apos; &#x1f4d6; &unknown;</table>");
        check(cells.get(5).col == 2 && cells.get(5).row == 2);
        check(cells.get(5).text.equals("<示例> \"x\" 'y' 📖 &unknown;"));
        rejected(() -> SchoolWeb.parse("<html>请登录</html>"));
        rejected(() -> SchoolWeb.parse("<table>" + HEADER + "<td>不完整"));
        rejected(() -> SchoolWeb.parse("<table>" + HEADER + "<td rowspan=999999999999></table>"));
        rejected(() -> SchoolWeb.parse("<table>" + HEADER + "<td colspan=300></table>"));
        rejected(() -> SchoolWeb.parse("<script>" + GRID));

        for (String bad : new String[] {null, "", LINK.replace("https:", "http:"),
                LINK.replace(".cn/", ".cn.invalid/"), LINK.replace(".cn/", ".cn@invalid/"),
                LINK.replace(".cn/", ".cn:1234/"), LINK.replace("/report/", "/a/../report/"),
                LINK + "#private-marker", LINK + "&rpx=x", LINK + "&v%5Ftype=xskb",
                LINK + "&RPX=unknown", LINK + ";rpx=other", BASE + "?v_type=xskb", BASE,
                LINK.replace("xskb.rpx", "other.rpx"), LINK.replace("v_type=xskb", "v_type=js"),
                LINK + "&s=%xx", LINK + "&s=private-marker\nname"}) {
            rejected(() -> SchoolWeb.fetch(bad));
        }
        rejected(()->SchoolWeb.fetch("https://127.0.0.1/course"));
        rejected(()->SchoolWeb.fetch("https://evil.invalid/xskb"));
        rejected(()->SchoolWeb.fetch("https://test.edu.cn.invalid/course"));
        check(opens == 0);
        verify(SchoolWeb.fetch("https://demo.edu.cn/report/reportJsp/showReport.jsp?rpx=demo/xskb.rpx&v_type=xskb"));
        verify(SchoolWeb.fetch("https://demo.chaoxing.com/course/timetable?view=1"));
        verify(SchoolWeb.fetch("https://demo.edu.cn/xskb/index.html"));
        for (String separator : new String[]{"&", "&amp;", "\\&", "\\u0026"}) {
            verify(SchoolWeb.fetch(LINK.replace("&", separator)));
        }
        verify(SchoolWeb.fetch(BASE + "?" + QUERY.replace("/", "%2F") + "&other=example"));
        type = "text/html; charset = \"GBK\"";
        bytes = HTML.getBytes("GBK");
        verify(SchoolWeb.fetch(LINK));
        type = "text/html; charset=UTF-8";
        bytes = HTML.getBytes(StandardCharsets.UTF_8);
        for (int error : new int[]{301, 302, 307, 401, 403, 500, 0, -1}) {
            status = error;
            rejected(() -> SchoolWeb.fetch(LINK));
        }
        status = 200;
        length = 8 * 1024 * 1024;
        rejected(() -> SchoolWeb.fetch(LINK));
        length = -1;
        gzip = true;
        bytes = compress(bytes);
        verify(SchoolWeb.fetch(LINK));
        bytes = compress(new byte[2 * 1024 * 1024 + 1]);
        rejected(() -> SchoolWeb.fetch(LINK));
        check(opens == closes);
        java.lang.System.out.println("WebTests passed. Offline only.");
    }

    private static byte[] compress(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(out)) {
            zip.write(data);
        }
        return out.toByteArray();
    }
}
