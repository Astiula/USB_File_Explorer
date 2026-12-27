package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static pl.usbexplorer.Disk.*;

final class Ntfs extends Tree {
    private final int cluster, recordSize;
    private final Stream mft;

    Ntfs(Disk disk, byte[] boot) throws IOException {
        super(disk);
        int sector = u16(boot,11);
        cluster = sector*u8(boot,13);
        check(power(sector) && sector>=512 && sector<=4096 && power(cluster) && cluster<=2097152);
        int scale = boot[64];
        check(scale >= -16 && scale <= 64);
        recordSize = scale<0 ? 1<<-scale : cluster*scale;
        check(power(recordSize) && recordSize>=512 && recordSize<=65536);
        byte[] first = disk.read(Math.multiplyExact(u64(boot,48),(long)cluster),recordSize);
        fix(first,"FILE");
        mft = attribute(first,0x80,"");
        type = "NTFS";
        root = new Entry("/",true,5,0);
    }

    // Undo multi-sector update sequence protection before parsing FILE/INDX.
    private void fix(byte[] b, String magic) throws IOException {
        int p = u16(b,4), n = u16(b,6)-1;
        check(has(b,0,magic) && p>=8 && n>=1 && p+2*n+2<=b.length);
        int stride = b.length/n;
        check(stride*n==b.length && power(stride) && stride>=512 && stride<=4096);
        for (int i=1; i<=n; i++) {
            int end = stride*i-2;
            check(u16(b,end)==u16(b,p));
            b[end]=b[p+2*i];
            b[end+1]=b[p+2*i+1];
        }
    }

    private byte[] record(Entry e) throws IOException {
        long id = e.id & 0xffffffffffffL;
        byte[] b = mft.read(Math.multiplyExact(id,(long)recordSize),recordSize);
        fix(b,"FILE");
        check((u16(b,22)&3)==(e.directory?3:1));
        check(e.id>>>48==0 || e.id>>>48==u16(b,16));
        return b;
    }

    private Stream attribute(byte[] record, int kind, String name) throws IOException {
        int end = (int)u32(record,24);
        check(end>=48 && end<=record.length);
        for (int p=u16(record,20); p+8<=end;) {
            if (u32(record,p)==0xffffffffL) break;
            int len = (int)u32(record,p+4);
            check(len>=24 && len<=end-p);
            if (u32(record,p)==kind) {
                int n=u8(record,p+9)*2, off=u16(record,p+10);
                check(off+n<=len);
                if (name.equals(new String(record,p+off,n,UTF_16LE))) {
                    if ((u16(record,p+12)&0x40ff)!=0)
                        throw new IOException("Skompresowane lub zaszyfrowane dane NTFS");
                    return new Stream(Arrays.copyOfRange(record,p,p+len));
                }
            }
            p+=len;
        }
        throw new IOException("Brak atrybutu NTFS lub dodatkowe rekordy MFT");
    }

    private static long number(byte[] b, int p, int n) {
        long v=0;
        for (int i=n-1; i>=0; i--) v=(v<<8)|u8(b,p+i);
        return v;
    }

    private final class Stream implements Source {
        final long size, initialized;
        final TreeMap<Long,Long> runs = new TreeMap<>();
        byte[] resident;
        long mapped;

        Stream(byte[] a) throws IOException {
            if (a[8]==0) {
                int start=u16(a,20);
                initialized=size=u32(a,16);
                check(start>=24 && size<=a.length-start);
                resident=Arrays.copyOfRange(a,start,start+(int)size);
                return;
            }
            check(a.length>=64 && u64(a,16)==0);
            size=u64(a,48);
            initialized=u64(a,56);
            check(initialized>=0 && initialized<=size);
            long lcn=0;
            int p=u16(a,32);
            check(p>=64);
            while (p<a.length && a[p]!=0) {
                int h=u8(a,p++), n=h&15, d=h>>4;
                check(n>0 && n<=8 && d<=8 && p+n+d<=a.length);
                long count=number(a,p,n);
                check(count>0);
                p+=n;
                long physical=-1;
                if (d>0) {
                    int shift=(8-d)*8;
                    long delta=(number(a,p,d)<<shift)>>shift;
                    lcn=Math.addExact(lcn,delta);
                    check(lcn>=0 && lcn<=disk.length/cluster-count);
                    physical=lcn*cluster;
                }
                runs.put(mapped,physical);
                mapped=Math.addExact(mapped,Math.multiplyExact(count,(long)cluster));
                p+=d;
            }
            check(p<a.length);
        }

        public byte[] read(long p, int n) throws IOException {
            check(p>=0 && n>=0 && n<=4194304 && p<=size-n);
            if (resident!=null) return Arrays.copyOfRange(resident,(int)p,(int)p+n);
            byte[] data=new byte[n];
            for (int done=0; done<n && p<initialized;) {
                check(p<mapped);
                Map.Entry<Long,Long> run=runs.floorEntry(p);
                Long next=runs.higherKey(p);
                long end=Math.min(initialized,next==null?mapped:next);
                int chunk=(int)Math.min(n-done,end-p);
                if (run.getValue()!=-1) {
                    long pos=run.getValue()+(p-run.getKey());
                    System.arraycopy(disk.read(pos,chunk),0,data,done,chunk);
                }
                p+=chunk;
                done+=chunk;
            }
            return data;
        }
    }

    private void index(byte[] b, int base, List<Entry> entries) throws IOException {
        check(base+16<=b.length);
        int first=(int)u32(b,base), length=(int)u32(b,base+4);
        check(first>=16 && length<=b.length-base && length>=first);
        int end=base+length;
        for (int p=base+first; p+16<=end;) {
            int len=u16(b,p+8), key=u16(b,p+10);
            if ((b[p+12]&2)!=0) return;
            check(len>=16 && len<=end-p && key>=66 && key<=len-16);
            long ref=u64(b,p);
            int k=p+16, chars=u8(b,k+64);
            check(66+2*chars<=key);
            if ((ref&0xffffffffffffL)>=16 && b[k+65]!=2) {
                String name=new String(b,k+66,2*chars,UTF_16LE);
                entries.add(new Entry(name,(u32(b,k+56)&0x10000000)!=0,ref,u64(b,k+48)));
                check(entries.size()<=100000);
            }
            p+=len;
        }
        throw new IOException("Niepełny indeks NTFS");
    }

    List<Entry> list(Entry dir) throws IOException {
        List<Entry> result=new ArrayList<>();
        byte[] file=record(dir);
        Stream top=attribute(file,0x90,"$I30");
        check(top.size>=32 && top.size<=65536);
        byte[] b=top.read(0,(int)top.size);
        index(b,16,result);
        if ((b[28]&1)!=0) {
            int block=(int)u32(b,8);
            check(power(block) && block>=512 && block<=65536);
            Stream nodes=attribute(file,0xa0,"$I30"), bits=attribute(file,0xb0,"$I30");
            long count=nodes.size/block;
            check(count<=65536 && nodes.size%block==0);
            byte[] used=bits.read(0,(int)((count+7)/8));
            for (int i=0; i<count; i++) if ((used[i/8]&(1<<(i%8)))!=0) {
                byte[] node=nodes.read((long)i*block,block);
                fix(node,"INDX");
                index(node,24,result);
            }
        }
        return result;
    }

    void copy(Entry file, OutputStream out) throws IOException {
        Stream data=attribute(record(file),0x80,"");
        check(data.resident!=null || data.mapped>=data.initialized);
        transfer(data,data.size,out);
    }
}
