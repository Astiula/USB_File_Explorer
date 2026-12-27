package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;
import static pl.usbexplorer.Disk.*;

final class Hfs extends Tree {
    private final boolean plus;
    private final long base, block;
    private final Fork catalog;
    private final int nodeSize;
    private final long firstLeaf;

    private static int word(byte[] b,int p) { return u8(b,p)*256+u8(b,p+1); }
    private static long dword(byte[] b,int p) { return word(b,p)*65536L+word(b,p+2); }
    private static long wide(byte[] b,int p) { return dword(b,p)<<32|dword(b,p+4); }

    Hfs(Disk d,byte[] header) throws IOException {
        super(d);
        plus=has(header,0,"H+") || has(header,0,"HX");
        type=plus?"HFS+":"HFS";
        base=plus?0:512L*word(header,28);
        block=dword(header,plus?40:20);
        check(block>=512 && block<=16777216 && block%512==0);
        catalog=plus?new Fork(header,288,wide(header,272)):new Fork(header,150,dword(header,146));
        byte[] h=catalog.read(0,512);
        check(h[8]==1);
        nodeSize=word(h,32);
        firstLeaf=dword(h,24);
        check(power(nodeSize) && nodeSize>=512 && nodeSize<=32768 && firstLeaf!=0);
        root=new Entry("/",true,2,0);
    }

    private final class Fork implements Source {
        final long size;
        final long[] at=new long[plus?8:3], lengths=new long[at.length];

        Fork(byte[] b,int pos,long length) throws IOException {
            size=length;
            check(size>=0 && size<=disk.length);
            long capacity=0;
            for (int i=0;i<at.length;i++,pos+=plus?8:4) {
                at[i]=base+(plus?dword(b,pos):word(b,pos))*block;
                lengths[i]=(plus?dword(b,pos+4):word(b,pos+2))*block;
                check(lengths[i]==0 || at[i]<=disk.length-lengths[i]);
                capacity+=lengths[i];
            }
            if (capacity<size) throw new IOException("Wymagany dodatkowy indeks fragmentów HFS");
        }

        public byte[] read(long p,int n) throws IOException {
            check(p>=0 && p<=size-n);
            byte[] data=new byte[n];
            int done=0;
            for (int i=0;i<at.length && done<n;i++) {
                if (p>=lengths[i]) { p-=lengths[i]; continue; }
                int take=(int)Math.min(n-done,lengths[i]-p);
                System.arraycopy(disk.read(at[i]+p,take),0,data,done,take);
                done+=take;
                p=0;
            }
            check(done==n);
            return data;
        }
    }

    private String classicName(byte[] b,int p,int count) {
        String high="ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø"+
                "¿¡¬√ƒ≈∆«»… ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ";
        StringBuilder s=new StringBuilder();
        for (int i=0;i<count;i++) {
            int value=u8(b,p+i);
            s.append(value<128?(char)value:high.charAt(value-128));
        }
        return s.toString();
    }

    List<Entry> list(Entry dir) throws IOException {
        List<Entry> files=new ArrayList<>();
        long leaf=firstLeaf;
        Set<Long> visited=new HashSet<>();
        while (leaf!=0) {
            check(visited.add(leaf) && visited.size()<=65536);
            long pos=leaf*nodeSize;
            byte[] node=catalog.read(pos,nodeSize);
            check(node[8]==-1);
            int count=word(node,10);
            check(count<=(nodeSize-16)/2);
            for (int i=0;i<count;i++) {
                int p=word(node,nodeSize-2-i*2), end=word(node,nodeSize-4-i*2);
                check(p>=14 && p+8<=end && end<=nodeSize-2*(count+1));
                long parent=dword(node,p+2);
                if (parent>dir.id) return files;
                if (parent!=dir.id) continue;
                int body=p+(plus?2+word(node,p):((u8(node,p)+2)&~1));
                check(body>=p+7 && body+2<=end);
                int kind=plus?word(node,body):u8(node,body);
                if (kind!=1 && kind!=2) continue;
                int n=plus?word(node,p+6)*2:u8(node,p+6);
                int start=p+(plus?8:7);
                check(n>0 && start+n<=body);
                String name=plus?new String(node,start,n,UTF_16BE):classicName(node,start,n);
                if (kind==1) {
                    check(body+12<=end);
                    files.add(new Entry(name,true,dword(node,body+(plus?8:6)),0));
                } else {
                    check(body+(plus?248:102)<=end);
                    long size=plus?wide(node,body+88):dword(node,body+26);
                    files.add(new Entry(name,false,pos+body,size));
                }
                check(files.size()<=100000);
            }
            leaf=dword(node,0);
        }
        return files;
    }

    void copy(Entry file,OutputStream out) throws IOException {
        byte[] record=catalog.read(file.id,plus?248:102);
        if (plus && ((record[41]&32)!=0 || (word(record,42)&0xf000)!=0x8000))
            throw new IOException("Skompresowany lub specjalny plik HFS+");
        Fork data=new Fork(record,plus?104:74,file.size);
        transfer(data,data.size,out);
    }
}
