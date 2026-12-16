package cn.xiaomeng.bell;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Read populated cells from the first visible BIFF8 worksheet. No formula evaluation or external I/O. */
final class SchoolXls {
    private static final int MAX_FILE = 4 * 1024 * 1024;
    private static final int MAX_ITEMS = 16384;
    private static final int MAX_TEXT = 1_000_000;

    static final class Cell {
        final int row, col, rowSpan, colSpan;
        final String text;

        Cell(int row, int col, int rowSpan, int colSpan, String text) {
            this.row = row;
            this.col = col;
            this.rowSpan = rowSpan;
            this.colSpan = colSpan;
            this.text = text;
        }
    }

    private SchoolXls() {}

    static List<Cell> read(byte[] file) throws IOException {
        if (file == null || file.length < 512 || i64(file, 0) != 0xe11ab1a1e011cfd0L) {
            throw new IOException("请选择学校导出的 Excel 97–2003 课表（.xls）");
        }
        if (file.length > MAX_FILE) throw new IOException("课表文件不能超过 4 MB");
        return sheet(workbook(file));
    }

    private static void check(boolean valid) throws IOException {
        if (!valid) throw new IOException("课表文件不完整或格式不受支持，请重新导出 .xls");
    }

    private static int u16(byte[] data, int p) {
        return (data[p] & 255) | ((data[p+1] & 255) << 8);
    }

    private static int i32(byte[] data, int p) {
        return u16(data,p) | (u16(data,p+2) << 16);
    }

    private static long i64(byte[] data,int p) {
        return (i32(data,p) & 0xffffffffL) | ((long)i32(data,p+4) << 32);
    }

    // CFB sector ids start after the file header. A mini stream has no header.
    private static byte[] chain(byte[] src, int base, int size, int[] fat, int id, int length)
            throws IOException {
        int count = (src.length-base)/size;
        check(length >= -1 && length <= count*size);
        boolean[] seen = new boolean[count];
        ByteArrayOutputStream out = new ByteArrayOutputStream(length < 0 ? size : length);
        while (id != -2) {
            check(id >= 0 && id < count && id < fat.length && !seen[id]);
            seen[id] = true;
            int take = length < 0 ? size : Math.min(size, length-out.size());
            check(take > 0);
            out.write(src, base+id*size, take);
            id = fat[id];
        }
        check(length < 0 || out.size() == length);
        return out.toByteArray();
    }

    private static byte[] workbook(byte[] file) throws IOException {
        int version = u16(file,26), shift = u16(file,30);
        check(u16(file,28)==0xfffe && u16(file,32)==6 && i32(file,56)==4096);
        check((version==3 && shift==9) || (version==4 && shift==12));
        int size = 1 << shift;
        check(file.length % size == 0);
        int sectors = file.length/size-1;
        int fatCount = i32(file,44);
        // With this file size limit, all FAT sector numbers fit the header DIFAT.
        check(fatCount > 0 && fatCount <= 109 && fatCount <= sectors && i32(file,72)==0);
        int[] fat = new int[fatCount*(size/4)];
        for (int i=0; i<fatCount; ++i) {
            int n = i32(file,76+i*4);
            check(n>=0 && n<sectors);
            int p = (n+1)*size;
            for (int j=0; j<size/4; ++j) fat[i*(size/4)+j] = i32(file,p+4*j);
        }
        byte[] dir = chain(file,size,size,fat,i32(file,48),-1);
        check(dir.length>=128 && dir[66]==5);
        for (int i=128; i+128<=dir.length; i+=128) {
            if (dir[i+66]!=2) continue;
            int bytes = u16(dir,i+64);
            check(bytes>=2 && bytes<=64 && bytes%2==0);
            String name = new String(dir,i,bytes-2,StandardCharsets.UTF_16LE);
            if (!"Workbook".equalsIgnoreCase(name) && !"Book".equalsIgnoreCase(name)) continue;
            int start = i32(dir,i+116), length = i32(dir,i+120);
            check(length>0 && length<=file.length && (version==3 || i32(dir,i+124)==0));
            if (length>=4096) return chain(file,size,size,fat,start,length);

            int miniSectors = i32(file,64), rootLength = i32(dir,120);
            check(miniSectors>0 && miniSectors<=sectors && rootLength>=64);
            byte[] table = chain(file,size,size,fat,i32(file,60),miniSectors*size);
            int[] miniFat = new int[table.length/4];
            for (int j=0; j<miniFat.length; ++j) miniFat[j]=i32(table,j*4);
            byte[] root = chain(file,size,size,fat,i32(dir,116),rootLength);
            return chain(root,0,64,miniFat,start,length);
        }
        throw new IOException("文件中没有找到 Excel 课表");
    }

    // BIFF8 CONTINUE adds an encoding byte only when it splits character data.
    private static final class Strings {
        final byte[] src;
        int pos, end;
        int budget = MAX_TEXT;

        Strings(byte[] src, int pos, int end) {
            this.src=src;
            this.pos=pos;
            this.end=end;
        }

        void next() throws IOException {
            check(end+4<=src.length && u16(src,end)==0x003c);
            pos=end+4;
            end=pos+u16(src,end+2);
            check(end>pos && end<=src.length);
        }

        int raw() throws IOException {
            if (pos==end) next();
            return src[pos++] & 255;
        }

        int word() throws IOException { return raw() | (raw()<<8); }

        String text() throws IOException {
            int chars=word(), flags=raw();
            check(chars<=32767 && chars<=budget);
            budget-=chars;
            int runs=(flags&8)==0 ? 0 : word();
            int ext=(flags&4)==0 ? 0 : word() | (word()<<16);
            check(ext>=0 && ext<=src.length && runs<=chars+1);
            boolean wide=(flags&1)!=0;
            StringBuilder value=new StringBuilder(chars);
            for (int i=0; i<chars; i++) {
                if (pos==end) {
                    next();
                    wide=(raw()&1)!=0;
                }
                check(pos+(wide?2:1)<=end);
                value.append((char)(wide?word():raw()));
            }
            // Formatting and phonetic data are not part of the displayed cell value.
            for (int skip=4*runs+ext; skip>0;) {
                if (pos==end) next();
                int n=Math.min(skip,end-pos);
                pos+=n;
                skip-=n;
            }
            return value.toString();
        }
    }

    private static String number(double value) throws IOException {
        check(!Double.isNaN(value) && !Double.isInfinite(value));
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String rk(int encoded) throws IOException {
        double value = (encoded&2)!=0 ? encoded>>2 :
                Double.longBitsToDouble(((long)encoded & 0xfffffffcL)<<32);
        return number((encoded&1)!=0 ? value/100 : value);
    }

    private static List<Cell> sheet(byte[] data) throws IOException {
        check(data.length>=8 && u16(data,0)==0x809 && u16(data,4)==0x0600 && u16(data,6)==5);
        int offset=-1;
        String[] strings=new String[0];
        boolean globalsEnd=false;
        for (int p=0; p+4<=data.length;) {
            int type=u16(data,p), size=u16(data,p+2);
            p+=4;
            int end=p+size;
            check(end<=data.length);
            if (type==0x000a) { globalsEnd=true; break; }
            if (type==0x002f) throw new IOException("暂不支持加密的课表");
            if (type==0x0085 && size>=8 && offset<0 && data[p+4]==0 && data[p+5]==0) {
                offset=i32(data,p);
            }
            if (type==0x00fc) {
                check(size>=8 && strings.length==0);
                int count=i32(data,p+4);
                check(count>=0 && count<=MAX_ITEMS && count<=i32(data,p));
                strings=new String[count];
                Strings reader=new Strings(data,p+8,end);
                for (int i=0;i<count;++i) strings[i]=reader.text();
                end=reader.end;
            }
            p=end;
        }
        check(globalsEnd && offset>=0 && offset<=data.length-8 && u16(data,offset)==0x809
                && u16(data,offset+4)==0x0600 && u16(data,offset+6)==0x0010);
        TreeMap<Integer,String> values=new TreeMap<>();
        Map<Integer,Integer> spans=new HashMap<>();
        int budget=MAX_TEXT;
        boolean finished=false;
        for (int p=offset; p+4<=data.length;) {
            int type=u16(data,p), size=u16(data,p+2);
            p+=4;
            int end=p+size;
            check(end<=data.length);
            if (type==0x000a) { finished=true; break; }
            if (type==0x00e5) {
                check(size>=2);
                int n=u16(data,p);
                check(size==2+8*n && spans.size()+n<=MAX_ITEMS);
                for (int j=p+2; j<end; j+=8) {
                    int r=u16(data,j), last=u16(data,j+2), c=u16(data,j+4), right=u16(data,j+6);
                    check(r<=last && c<=right && right<256);
                    spans.put(r*256+c, (last-r)*256+right-c);
                }
            } else if (type==0x00fd || type==0x0204 || type==0x0203 || type==0x027e || type==0x00bd) {
                check(size>=6);
                int row=u16(data,p), col=u16(data,p+2);
                check(col<256);
                if (type==0x00bd) {
                    check(size>=12 && (size-6)%6==0);
                    int last=u16(data,end-2);
                    check(last<256 && last-col+1==(size-6)/6);
                    for (int j=p+4;j<end-2;j+=6) {
                        String val=rk(i32(data,j+2));
                        budget-=val.length();
                        values.put(row*256+col++,val);
                    }
                } else {
                    String val;
                    if (type==0x00fd) {
                        check(size>=10);
                        int idx=i32(data,p+6);
                        check(idx>=0 && idx<strings.length);
                        val=strings[idx];
                    } else if (type==0x0204) {
                        Strings reader=new Strings(data,p+6,end);
                        val=reader.text();
                        end=reader.end;
                    } else if (type==0x0203) {
                        check(size>=14);
                        val=number(Double.longBitsToDouble(i64(data,p+6)));
                    } else {
                        check(size>=10);
                        val=rk(i32(data,p+6));
                    }
                    budget-=val.length();
                    if (!val.isEmpty()) values.put(row*256+col,val);
                }
                check(budget>=0 && values.size()<=MAX_ITEMS);
            }
            p=end;
        }
        check(finished && !values.isEmpty());
        List<Cell> output=new ArrayList<>(values.size());
        for (Map.Entry<Integer,String> entry : values.entrySet()) {
            int key=entry.getKey(), span=spans.getOrDefault(key,0);
            output.add(new Cell(key/256,key%256,span/256+1,span%256+1,entry.getValue()));
        }
        return output;
    }
}
