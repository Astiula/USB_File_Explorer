package pl.usbexplorer;

import java.io.*;
import java.util.*;
import java.util.zip.CRC32;
import static java.nio.charset.StandardCharsets.*;

final class Disk {
    interface Source {
        byte[] read(long offset, int count) throws IOException;
    }

    final Source source;
    final long length;
    final int sector;

    Disk(Source source, long length, int sector) {
        this.source = source;
        this.length = length;
        this.sector = sector;
    }

    static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("Nieprawidłowe lub nieobsługiwane metadane dysku");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    byte[] read(long offset, int count) throws IOException {
        check(offset >= 0 && count >= 0 && count <= 4194304 && offset <= length - count);
        byte[] result = source.read(offset, count);
        check(result.length == count);
        return result;
    }

    static int u8(byte[] b, int i) { return b[i] & 255; }
    static int u16(byte[] b, int i) { return u8(b,i) | u8(b,i+1)<<8; }
    static long u32(byte[] b, int i) { return u16(b,i) | (long)u16(b,i+2)<<16; }
    static long u64(byte[] b, int i) { return u32(b,i) | u32(b,i+4)<<32; }
    static boolean has(byte[] b, int i, String s) {
        return new String(b,i,s.length(),US_ASCII).equals(s);
    }
    static boolean power(int n) { return n > 0 && (n & (n-1)) == 0; }

    private Disk slice(long first, long count) throws IOException {
        check(first > 0 && count > 0 && first <= length/sector - count);
        return new Disk((p,n) -> read(first*sector+p,n),count*sector,sector);
    }

    private static long crc(byte[] data, int length) {
        CRC32 crc = new CRC32();
        crc.update(data,0,length);
        return crc.getValue();
    }

    private void gpt(List<Disk> result, byte[] header) throws IOException {
        int size = (int)u32(header,12);
        check(size >= 92 && size <= sector);
        long sum = u32(header,16);
        Arrays.fill(header,16,20,(byte)0);
        check(crc(header,size) == sum && u64(header,24) == 1);
        long start = u64(header,72), count = u32(header,80), stride = u32(header,84);
        check(start >= 2 && start < length/sector && count <= 4096 && stride >= 128 && stride <= 1024);
        byte[] table = read(start*sector,(int)(count*stride));
        check(crc(table,table.length) == u32(header,88));
        for (int i=0; i<table.length; i+=stride) {
            if ((u64(table,i) | u64(table,i+8)) == 0) continue;
            long a = u64(table,i+32), z = u64(table,i+40);
            check(a >= u64(header,40) && z >= a && z <= u64(header,48));
            result.add(slice(a,z-a+1));
            check(result.size() <= 128);
        }
    }

    private static boolean boot(byte[] b) {
        return has(b,3,"NTFS    ") || has(b,3,"EXFAT   ") ||
            ((u8(b,0)==235 || u8(b,0)==233) && power(u16(b,11)) &&
                u16(b,11)>=512 && power(u8(b,13)) && u8(b,16)>0 && u8(b,16)<=2);
    }

    List<Disk> partitions() throws IOException {
        List<Disk> result = new ArrayList<>();
        byte[] first = read(0,512);
        if (!boot(first) && u16(first,510)==0xaa55) {
            byte[] header = read(sector,sector);
            if (has(header,0,"EFI PART")) gpt(result,header);
            else for (int i=446; i<510; i+=16) {
                int type = u8(first,i+4);
                if (type==238) throw new IOException("Nieprawidłowa tablica GPT");
                if (type!=0 && type!=5 && type!=15 && type!=133)
                    result.add(slice(u32(first,i+8),u32(first,i+12)));
            }
        }
        if (result.isEmpty()) result.add(this);
        return result;
    }

    Tree open() throws IOException {
        byte[] b = read(0,512);
        if (has(b,3,"NTFS    ")) return new Ntfs(this,b);
        if (has(b,3,"-FVE-FS-")) throw new IOException("Zaszyfrowano BitLockerem");
        if (boot(b)) return new Fat(this,b);
        if (length>=2048 && u16(read(1024,1024),56)==0xef53) return new Ext(this);
        if (length>=34816 && has(read(32768,6),1,"CD001")) return new Iso(this);
        throw new IOException("Nierozpoznany system plików");
    }

    static final class Entry {
        final String name;
        final boolean directory;
        final long id, size;
        long initialized;
        boolean contiguous;

        Entry(String name, boolean directory, long id, long size) {
            this.name = name;
            this.directory = directory;
            this.id = id;
            this.size = initialized = size;
        }
    }

    static abstract class Tree {
        final Disk disk;
        String type;
        Entry root;
        Tree(Disk disk) { this.disk = disk; }
        abstract List<Entry> list(Entry dir) throws IOException;
        abstract void copy(Entry file, OutputStream out) throws IOException;
        static void transfer(Source source, long length, OutputStream out) throws IOException {
            check(length>=0);
            for (long p=0; p<length;) {
                int n = (int)Math.min(65536,length-p);
                byte[] data = source.read(p,n);
                check(data.length==n);
                out.write(data);
                p+=n;
            }
        }
    }
}
