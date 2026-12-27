package pl.usbexplorer;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;
import static pl.usbexplorer.Disk.*;

final class Iso extends Tree {
    private boolean joliet;

    Iso(Disk d) throws IOException {
        super(d);
        type="ISO 9660";
        for (int sector=16; sector<80; sector++) {
            byte[] b=d.read(sector*2048,2048);
            if (!has(b,1,"CD001") || u8(b,0)==255) break;
            boolean unicode=b[0]==2 && has(b,88,"%/") && "@CE".indexOf(b[90])>=0;
            if (b[0]==1 || unicode) {
                check(u16(b,128)==2048);
                root=entry(b,156,"/");
                joliet=unicode;
                if (unicode) break;
            }
        }
        check(root!=null && root.directory);
    }

    private Entry entry(byte[] b, int p, String name) throws IOException {
        check(b[p+26]==0 && b[p+27]==0 && (b[p+25]&128)==0);
        long offset=(u32(b,p+2)+u8(b,p+1))*2048;
        long size=u32(b,p+10);
        check(offset<=disk.length-size);
        return new Entry(name,(b[p+25]&2)!=0,offset,size);
    }

    List<Entry> list(Entry dir) throws IOException {
        List<Entry> files=new ArrayList<>();
        check(dir.size<=67108864);
        for (long pos=0; pos<dir.size; pos+=2048) {
            byte[] b=disk.read(dir.id+pos,(int)Math.min(2048,dir.size-pos));
            for (int p=0; p<b.length && b[p]!=0;) {
                int len=u8(b,p);
                check(len>=34 && len<=b.length-p);
                int n=u8(b,p+32);
                check(n>0 && n<=len-33);
                if (n>1 || u8(b,p+33)>1) {
                    String name=new String(b,p+33,n,joliet?UTF_16BE:US_ASCII);
                    if (name.endsWith(";1")) name=name.substring(0,name.length()-2);
                    files.add(entry(b,p,name));
                    check(files.size()<=100000);
                }
                p+=len;
            }
        }
        return files;
    }

    void copy(Entry file, OutputStream out) throws IOException {
        transfer((p,n)->disk.read(file.id+p,n),file.size,out);
    }
}
