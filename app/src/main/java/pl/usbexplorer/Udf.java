package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;
import static pl.usbexplorer.Disk.*;

// ECMA-167 physical partition map. Do not interpret virtual, metadata or sparable maps.
final class Udf extends Tree {
    private final int block;
    private final long start, blocks;

    private static void tag(byte[] b, int id) throws IOException {
        int sum=0;
        for (int i=0;i<16;i++) if (i!=4) sum+=u8(b,i);
        check((sum&255)==u8(b,4) && u16(b,0)==id);
    }

    Udf(Disk disk,int block) throws IOException {
        super(disk);
        this.block=block;
        type="UDF";
        byte[] anchor=disk.read(256L*block,block);
        tag(anchor,2);
        long seq=u32(anchor,20), count=u32(anchor,16)/block;
        check(count>0 && count<=1024);
        byte[] desc=null, logical=null;
        for (int i=0;i<count;i++) {
            byte[] b=disk.read((seq+i)*block,block);
            int kind=u16(b,0);
            if (kind==8) break;
            if (kind==5) { tag(b,5); desc=b; }
            if (kind==6) { tag(b,6); logical=b; }
        }
        check(desc!=null && logical!=null && u32(logical,212)==block);
        check(u32(logical,268)==1 && u8(logical,440)==1 && u8(logical,441)==6 &&
                u16(logical,444)==u16(desc,22) && u16(logical,256)==0);
        start=u32(desc,188);
        blocks=u32(desc,192);
        check(start+blocks<=disk.length/block);
        byte[] set=sector(u32(logical,252));
        tag(set,256);
        check(u16(set,408)==0);
        root=new Entry("/",true,u32(set,404),0);
    }

    private byte[] sector(long pos) throws IOException {
        check(pos>=0 && pos<blocks);
        return disk.read((start+pos)*block,block);
    }

    private void content(Entry file,OutputStream out) throws IOException {
        byte[] b=sector(file.id);
        int id=u16(b,0);
        check(id==261 || id==266);
        tag(b,id);
        check(u8(b,27)==(file.directory?4:5));
        long remaining=u64(b,56);
        check(remaining>=0 && remaining<=disk.length && (!file.directory || remaining<=16777216));
        int kind=u16(b,34)&7;
        int base=id==261?176:216;
        long off=base+u32(b,base-8), length=u32(b,base-4);
        check(off+length<=block);
        if (kind==3) {
            check(remaining<=length);
            out.write(b,(int)off,(int)remaining);
            return;
        }
        check(kind<=1);
        int step=kind==0?8:16;
        for (int p=(int)off; p+step<=off+length && remaining>0; p+=step) {
            long len=u32(b,p), lba=u32(b,p+4);
            check(len<0x40000000 && (kind==0 || u16(b,p+8)==0));
            check(lba*block+len<=blocks*block);
            long n=Math.min(remaining,len);
            transfer((pos,size)->disk.read((start+lba)*block+pos,size),n,out);
            remaining-=n;
        }
        check(remaining==0);
    }

    List<Entry> list(Entry dir) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        content(dir,out);
        byte[] b=out.toByteArray();
        List<Entry> files=new ArrayList<>();
        for (int p=0; p+38<=b.length;) {
            if (u16(b,p)==0) { p=(p/block+1)*block; continue; }
            check(u16(b,p)==257 && u16(b,p+28)==0);
            int n=u8(b,p+19), pos=p+38+u16(b,p+36);
            check(pos+n<=b.length);
            if (n>1 && (b[p+18]&12)==0) {
                int code=u8(b,pos);
                check(code==8 || code==16);
                String name=new String(b,pos+1,n-1,code==8?ISO_8859_1:UTF_16BE);
                files.add(new Entry(name,(b[p+18]&2)!=0,u32(b,p+24),-1));
                check(files.size()<=100000);
            }
            p=(pos+n+3)&~3;
        }
        return files;
    }

    void copy(Entry file,OutputStream out) throws IOException {
        content(file,out);
    }
}
