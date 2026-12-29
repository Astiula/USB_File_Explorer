package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static pl.usbexplorer.Disk.*;

final class Ext extends Tree {
    private final int block, inodeSize, descriptor;
    private final long perGroup, total;
    private final Map<Long,byte[]> cache=new LinkedHashMap<>();

    Ext(Disk disk) throws IOException {
        super(disk);
        byte[] s=disk.read(1024,1024);
        long features=u32(s,96);
        // A stored checksum seed changes checksum calculation, not block layout.
        final long fileType=2, extents=64, wide=128, flexBg=512, checksumSeed=8192;
        long unknown=features & ~(fileType|extents|wide|flexBg|checksumSeed);
        if ((features&4)!=0) throw new IOException("Wymagane odtworzenie dziennika ext");
        if (unknown!=0) throw new IOException("Nieobsługiwane cechy ext 0x"+Long.toHexString(unknown));
        check(u32(s,24)<=6);
        block=1024<<(int)u32(s,24);
        inodeSize=u32(s,76)==0?128:u16(s,88);
        descriptor=(features&128)==0?32:u16(s,254);
        perGroup=u32(s,40);
        total=u32(s,0);
        check(perGroup>0 && inodeSize>=128 && inodeSize<=block && descriptor>=32 && descriptor<=block);
        type=(features&64)!=0?"ext4":(s[92]&4)!=0?"ext3":"ext2";
        root=new Entry("/",true,2,0);
    }

    private long offset(long id) throws IOException {
        check(id>0 && id<disk.length/block);
        return id*block;
    }

    private byte[] metadata(long id) throws IOException {
        if (!cache.containsKey(id)) {
            if (cache.size()>=64) cache.clear();
            cache.put(id,disk.read(offset(id),block));
        }
        return cache.get(id);
    }

    private byte[] inode(Entry e) throws IOException {
        check(e.id>=1 && e.id<=total);
        long group=(e.id-1)/perGroup;
        byte[] desc=disk.read(Math.max(block,2048)+group*descriptor,descriptor);
        long table=u32(desc,8);
        if (descriptor>=64) table|=(long)u16(desc,40)<<32;
        byte[] b=disk.read(offset(table)+(e.id-1)%perGroup*inodeSize,inodeSize);
        check((u16(b,0)&0xf000)==(e.directory?0x4000:0x8000));
        check((u32(b,32)&0x10000804)==0);
        return b;
    }

    private long extent(byte[] b, int p, long index, int limit) throws IOException {
        int n=u16(b,p+2), depth=u16(b,p+6);
        check(u16(b,p)==0xf30a && depth<=limit && n<=(p==40?4:(b.length-12)/12));
        for (int i=p+12*n; i>p; i-=12) {
            long delta=index-u32(b,i);
            if (delta<0) continue;
            if (depth>0) return extent(metadata(u32(b,i+4)|((long)u16(b,i+8)<<32)),0,index,depth-1);
            int length=u16(b,i+4);
            if (length>32768 || delta>=length) return 0;
            return (u32(b,i+8)|((long)u16(b,i+6)<<32))+delta;
        }
        return 0;
    }

    private long physical(byte[] b, long index) throws IOException {
        if ((u32(b,32)&0x80000)!=0) return extent(b,40,index,5);
        if (index<12) return u32(b,40+4*(int)index);
        index-=12;
        long fan=block/4, span=fan;
        for (int level=0; level<3; level++,span*=fan) {
            if (index>=span) { index-=span; continue; }
            long id=u32(b,88+4*level);
            while (span>1 && id!=0) {
                span/=fan;
                id=u32(metadata(id),4*(int)(index/span));
                index%=span;
            }
            return id;
        }
        throw new IOException("Nieprawidłowy indeks bloku ext");
    }

    private long size(byte[] inode) {
        return u32(inode,4) | u32(inode,108)<<32;
    }

    List<Entry> list(Entry dir) throws IOException {
        byte[] inode=inode(dir);
        long length=size(inode);
        check(length>=0 && length<=67108864);
        List<Entry> files=new ArrayList<>();
        for (long pos=0; pos<length; pos+=block) {
            long id=physical(inode,pos/block);
            if (id==0) continue;
            byte[] b=disk.read(offset(id),block);
            for (int p=0; p+8<=block;) {
                int n=u16(b,p+4), chars=u8(b,p+6), kind=u8(b,p+7);
                check(n>=8 && n<=block-p && chars<=n-8);
                long ino=u32(b,p);
                if (ino>0 && chars>0 && kind<=2) {
                    String name=new String(b,p+8,chars,UTF_8);
                    if (!name.equals(".") && !name.equals("..")) {
                        if (kind==0) {
                            try { inode(new Entry(name,true,ino,0)); kind=2; }
                            catch (IOException ignored) { kind=1; }
                        }
                        files.add(new Entry(name,kind==2,ino,-1));
                        check(files.size()<=100000);
                    }
                }
                p+=n;
            }
        }
        return files;
    }

    OpenFile open(Entry file) throws IOException {
        byte[] inode=inode(file);
        long length=size(inode);
        check(length>=0);
        return new OpenFile(length,(pos,count)->{
            byte[] data=new byte[count];
            for (int done=0;done<count;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                long id=physical(inode,pos/block);
                int start=(int)(pos%block);
                int n=Math.min(block-start,count-done);
                if (id!=0) System.arraycopy(disk.read(offset(id)+start,n),0,data,done,n);
                done+=n;
                pos+=n;
            }
            return data;
        });
    }
}
