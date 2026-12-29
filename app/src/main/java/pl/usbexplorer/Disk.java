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

    private static boolean extended(int type) {
        return type==5 || type==15 || type==0x85;
    }

    private void logicalPartitions(List<Disk> result) throws IOException {
        // This disk is already a bounded slice of the extended MBR partition.
        Set<Long> visited=new HashSet<>();
        long current=0;
        while (true) {
            check(current<length/sector && visited.size()<128 && visited.add(current));
            byte[] ebr=read(current*sector,512);
            check(u16(ebr,510)==0xaa55);
            int type=u8(ebr,450);
            if (type!=0) {
                long offset=u32(ebr,454);
                check(!extended(type) && type!=0xee && offset>0 && result.size()<128);
                result.add(slice(current+offset,u32(ebr,458)));
            }
            int link=u8(ebr,466);
            if (link==0) return;
            check(extended(link));
            current=u32(ebr,470);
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
        if (has(first,0,"ER") && u16(first,510)!=0xaa55) {
            int unit=u8(first,2)*256+u8(first,3);
            check(power(unit) && unit>=512 && unit<=4096);
            int count=1;
            for (int i=1;i<=count;i++) {
                byte[] entry=read((long)unit*i,512);
                check(has(entry,0,"PM"));
                java.nio.ByteBuffer map=java.nio.ByteBuffer.wrap(entry);
                count=map.getInt(4);
                check(count>0 && count<=128);
                if (has(entry,48,"Apple_HFS")) {
                    long pos=(map.getInt(8)&0xffffffffL)*unit;
                    long size=(map.getInt(12)&0xffffffffL)*unit;
                    check(pos>0 && size>0 && pos<=length-size);
                    result.add(new Disk((p,n)->read(pos+p,n),size,sector));
                }
            }
        } else if (!boot(first) && u16(first,510)==0xaa55) {
            byte[] header = read(sector,sector);
            if (has(header,0,"EFI PART")) gpt(result,header);
            else for (int i=446; i<510; i+=16) {
                int type = u8(first,i+4);
                if (type==238) throw new IOException("Nieprawidłowa tablica GPT");
                if (type==0) continue;
                Disk part=slice(u32(first,i+8),u32(first,i+12));
                if (extended(type)) part.logicalPartitions(result);
                else result.add(part);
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
        if (length>=2048) {
            byte[] header=read(1024,1024);
            if (has(header,0,"BD") || has(header,0,"H+") || has(header,0,"HX"))
                return new Hfs(this,header);
            if (u16(header,56)==0xef53) return new Ext(this);
        }
        if (has(b,32,"NXSB")) return new Apfs(this,b);
        for (int unit:new int[]{2048,512,1024,4096}) {
            if (length<257L*unit) continue;
            byte[] tag=read(256L*unit,16);
            if (u16(tag,0)==2 && u32(tag,12)==256) {
                try { return new Udf(this,unit); }
                catch (IOException e) {
                    if (!has(read(32768,6),1,"CD001")) throw e;
                }
            }
        }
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

    // A seekable read-only file. Keep data on the drive, including large movies.
    static final class OpenFile implements Source {
        final long size;
        private final Source source;
        OpenFile(long size,Source source) throws IOException {
            check(size>=0);
            this.size=size;
            this.source=source;
        }
        public byte[] read(long offset,int count) throws IOException {
            check(offset>=0 && count>=0 && count<=4194304);
            if (offset>=size || count==0) return new byte[0];
            int n=(int)Math.min(count,size-offset);
            byte[] data=source.read(offset,n);
            check(data.length==n);
            return data;
        }
    }

    // Ordered physical extents. A negative start denotes an explicit sparse range.
    static final class Extents implements Source {
        private final Disk disk;
        private long length;
        private final TreeMap<Long,Long> map=new TreeMap<>();
        Extents(Disk disk) { this.disk=disk; }
        void append(long offset,long count) throws IOException {
            check(count>=0 && count<=disk.length-length && (offset==-1 ||
                  (offset>=0 && offset<=disk.length-count)) && map.size()<131072);
            if (count==0) return;
            map.put(length,offset);
            length+=count;
        }
        OpenFile finish(long expected) throws IOException {
            check(length==expected);
            return new OpenFile(length,this);
        }
        public byte[] read(long p,int n) throws IOException {
            byte[] data=new byte[n];
            for (int done=0;done<n;) {
                Map.Entry<Long,Long> run=map.floorEntry(p);
                Long next=map.higherKey(p);
                int chunk=(int)Math.min(n-done,(next==null?length:next)-p);
                check(chunk>0);
                if (run.getValue()!=-1) {
                    long pos=run.getValue()+(p-run.getKey());
                    System.arraycopy(disk.read(pos,chunk),0,data,done,chunk);
                }
                done+=chunk;
                p+=chunk;
            }
            return data;
        }
    }

    static abstract class Tree {
        final Disk disk;
        String type;
        Entry root;
        Tree(Disk disk) { this.disk = disk; }
        abstract List<Entry> list(Entry dir) throws IOException;
        abstract OpenFile open(Entry file) throws IOException;
        final void copy(Entry file, OutputStream out) throws IOException {
            OpenFile input=open(file);
            transfer(input,input.size,out);
        }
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
