package cn.xiaomeng.bell;

import java.nio.file.Files;
import java.nio.file.Paths;

// Reuse the synthetic Android BIFF8 fixture. Never read a personal workbook.
public final class Fixture {
    public static void main(String[] args) throws Exception {
        var sample = XlsTests.class.getDeclaredMethod("sample", boolean.class);
        sample.setAccessible(true);
        Files.write(Paths.get(args[0]), (byte[])sample.invoke(null, false));
        Files.write(Paths.get(args[1]), (byte[])sample.invoke(null, true));
    }
}
