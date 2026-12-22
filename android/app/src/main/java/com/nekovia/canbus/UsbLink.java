package com.nekovia.canbus;
import android.hardware.usb.UsbDeviceConnection;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class UsbLink implements SerialClient.Link {
    private final UsbSerialPort port;
    private final UsbDeviceConnection connection;
    private final byte[] buf=new byte[512];
    private final SerialLineBuffer lines=new SerialLineBuffer();
    UsbLink(UsbSerialPort port,UsbDeviceConnection connection){this.port=port;this.connection=connection;}
    public void send(String line)throws IOException{
        port.write((line+"\n").getBytes(StandardCharsets.US_ASCII),3000);
    }
    public String readLine(long deadlineNs)throws IOException{
        while(System.nanoTime()<deadlineNs){
            String line=lines.poll();
            if(line!=null)return line;
            int ms=(int)Math.max(1,Math.min(200,(deadlineNs-System.nanoTime())/1000000L));
            int n=port.read(buf,ms);
            lines.append(buf,n);
        }
        return lines.poll();
    }
    public void clear()throws IOException{
        lines.clear();
        try{port.purgeHwBuffers(false,true);}catch(UnsupportedOperationException ignored){}
    }
    public void close()throws IOException{
        try{port.close();}finally{connection.close();}
    }
}
