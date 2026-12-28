package pl.usbexplorer;

import android.hardware.usb.*;
import java.io.*;

final class UsbLink implements Scsi.Link, Closeable {
    private final UsbDeviceConnection connection;
    private final UsbInterface storage;
    private UsbEndpoint input, output;

    static boolean storage(UsbDevice d) {
        for (int i=0; i<d.getInterfaceCount(); i++)
            if (d.getInterface(i).getInterfaceClass()==UsbConstants.USB_CLASS_MASS_STORAGE) return true;
        return false;
    }

    UsbLink(UsbManager manager, UsbDevice device, boolean takeOver) throws IOException {
        UsbInterface selected=null;
        for (int i=0; i<device.getInterfaceCount(); i++) {
            UsbInterface u=device.getInterface(i);
            if (u.getInterfaceClass()==8 && u.getInterfaceSubclass()==6 &&
                    u.getInterfaceProtocol()==80 && u.getAlternateSetting()==0) {
                selected=u;
                break;
            }
        }
        if (selected==null) throw new IOException("Wymagany tryb USB Mass Storage (SCSI/BOT). UAS jest nieobsługiwany.");
        storage=selected;
        for (int i=0;i<storage.getEndpointCount();i++) {
            UsbEndpoint ep=storage.getEndpoint(i);
            if (ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (ep.getDirection()==UsbConstants.USB_DIR_IN) input=ep;
            else output=ep;
        }
        if (input==null || output==null) throw new IOException("Brak kanałów USB Bulk");
        connection=manager.openDevice(device);
        if (connection==null) throw new IOException("Android nie otworzył urządzenia USB");
        if (!connection.claimInterface(storage,takeOver)) {
            connection.close();
            throw new Busy();
        }
    }

    int maxLun() {
        // USB Bulk-Only GET_MAX_LUN. A single-unit device may stall this request.
        byte[] response=new byte[1];
        int n=connection.controlTransfer(0xa1,0xfe,0,storage.getId(),response,1,1000);
        return n==1 && response[0]>=0 && response[0]<=15 ? response[0] : 0;
    }

    static final class Busy extends IOException {
        Busy() { super("Interfejs USB jest zajęty. Jeśli Android zamontował dysk, użyj pamięci systemowej."); }
    }

    private void transfer(UsbEndpoint ep, byte[] b) throws IOException {
        for (int off=0;off<b.length;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int len=Math.min(16384,b.length-off);
            int n=connection.bulkTransfer(ep,b,off,len,8000);
            if (n!=len) throw new IOException("Przerwany transfer USB. Podłącz dysk ponownie.");
            off+=n;
        }
    }
    public void send(byte[] b) throws IOException { transfer(output,b); }
    public void receive(byte[] b) throws IOException { transfer(input,b); }
    public void close() {
        try { connection.releaseInterface(storage); }
        finally { connection.close(); }
    }
}
