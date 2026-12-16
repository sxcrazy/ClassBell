package cn.xiaomeng.bell;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** The optional external file is read in memory. No cell values are logged or copied. */
public final class XlsTests {
    private static int checks;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("XLS check " + (checks+1));
        checks++;
    }

    private static void invalid(byte[] file) {
        try {
            SchoolXls.read(file);
            throw new AssertionError("Expected IOException");
        } catch (IOException expected) {
            checks++;
        }
    }

    private static void word(ByteBuffer out, int... values) {
        for (int value : values) out.putShort((short)value);
    }

    private static void entry(ByteBuffer out, int offset, String name, int type, int start, int length) {
        out.position(offset);
        out.put(name.getBytes(StandardCharsets.UTF_16LE));
        out.putShort(offset+64,(short)(2*name.length()+2)).put(offset+66,(byte)type);
        out.putInt(offset+116,start).putLong(offset+120,length);
    }

    // Synthetic workbook, including a change of byte width inside one shared string.
    private static byte[] sample(boolean small) {
        ByteBuffer book=ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        word(book,0x0809,4,0x0600,5, 0x0085,9);
        int sheet=book.position();
        book.putInt(0).putInt(0).put((byte)'A');
        word(book,0x00fc,14);
        book.putInt(1).putInt(1);
        word(book,6);
        book.put((byte)0).put((byte)'A').put((byte)10).put((byte)10);
        word(book,0x003c,7);
        book.put((byte)1);
        book.put("字B\n".getBytes(StandardCharsets.UTF_16LE));
        word(book,0x000a,0);
        book.putInt(sheet,book.position());
        word(book,0x0809,4,0x0600,0x10, 0x00fd,10, 8,2,0);
        book.putInt(0);
        word(book,0x00e5,10,1,8,10,2,3);
        word(book,0x0203,14,1,0,0);
        book.putDouble(3);
        word(book,0x027e,10,2,0,0);
        book.putInt((4<<2)|2);
        word(book,0x00bd,18,3,0,0);
        book.putInt((5<<2)|2);
        word(book,0);
        book.putInt((625<<2)|3);
        word(book,1, 0x000a,0);
        int len=small ? book.position() : 4096;
        ByteBuffer out=ByteBuffer.allocate(small?2560:5632).order(ByteOrder.LITTLE_ENDIAN);
        out.putLong(0xe11ab1a1e011cfd0L);
        out.position(26);
        word(out,3,0xfffe,9,6);
        out.putInt(44,1).putInt(48,0).putInt(56,4096).putInt(60,small?3:-2);
        out.putInt(64,small?1:0).putInt(68,-2).putInt(76,1);
        entry(out,512,"Root Entry",5,small?2:-2,small?512:0);
        entry(out,640,"Workbook",2,small?0:2,len);
        out.putInt(1024,-2).putInt(1028,-3);
        out.position(1536);
        out.put(book.array(),0,len);
        if (small) {
            out.putInt(1032,-2).putInt(1036,-2);
            for(int j=0;j*64<len;++j) out.putInt(2048+j*4,(j+1)*64<len ? j+1 : -2);
        } else {
            for(int j=2;j<10;++j) out.putInt(1024+j*4,j==9 ? -2 : j+1);
        }
        return out.array();
    }

    private static void synthetic(boolean small) throws IOException {
        byte[] file=sample(small);
        List<SchoolXls.Cell> cells=SchoolXls.read(file);
        check(cells.size()==5);
        check(cells.get(0).text.equals("3") && cells.get(1).text.equals("4"));
        check(cells.get(2).text.equals("5") && cells.get(3).text.equals("6.25"));
        SchoolXls.Cell value=cells.get(4);
        check(value.row==8 && value.col==2 && value.rowSpan==3 && value.colSpan==2);
        check("A\n\n字B\n".equals(value.text));
        for(int n=0;n<file.length;n+=512) invalid(Arrays.copyOf(file,n));
        byte[] cycle=file.clone();
        ByteBuffer.wrap(cycle).order(ByteOrder.LITTLE_ENDIAN).putInt(small?2048:1032,small?0:2);
        invalid(cycle);
        Random random=new Random(742);
        for(int n=0;n<1000;n++) {
            byte[] changed=file.clone();
            for(int j=0;j<4;j++) changed[random.nextInt(changed.length)]=(byte)random.nextInt(256);
            // Some changes only affect padding. Malformed records must not throw unchecked exceptions.
            try { SchoolXls.read(changed); } catch (IOException rejected) { }
            checks++;
        }
    }

    public static void main(String[] args) throws IOException {
        invalid(null);
        invalid(new byte[512]);
        synthetic(false);
        synthetic(true);
        for(String path : args) {
            byte[] bytes=Files.readAllBytes(Paths.get(path));
            List<SchoolXls.Cell> result=SchoolXls.read(bytes);
            int last=-1, merged=0, multiline=0, groups=0;
            for (SchoolXls.Cell cell : result) {
                int key=cell.row*256+cell.col;
                check(last<key && cell.rowSpan>=1 && cell.colSpan>=1);
                last=key;
                if (cell.rowSpan>1 || cell.colSpan>1) merged++;
                if (cell.text.contains("\n")) multiline++;
                if (cell.text.contains("\n\n")) groups++;
            }
            check(!result.isEmpty() && merged>0 && multiline>0 && groups>0);
            System.out.println("Workbook cells="+result.size()+" merged="+merged+
                    " multiline="+multiline+" multiple groups="+groups);
        }
        System.out.println("PASS "+checks+" checks");
    }
}
