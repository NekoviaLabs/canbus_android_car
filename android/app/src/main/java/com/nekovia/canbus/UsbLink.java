package com.nekovia.canbus;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

final class UsbLink implements SerialClient.Link {
    private final UsbSerialPort port;
    private final byte[] buf=new byte[512];
    private final StringBuilder pending=new StringBuilder();
    private final ArrayDeque<String> lines=new ArrayDeque<>();
    private boolean overflow=false;
    UsbLink(UsbSerialPort port){this.port=port;}
    public void send(String line)throws IOException{
        port.write((line+"\n").getBytes(StandardCharsets.US_ASCII),3000);
    }
    public String readLine(long deadlineNs)throws IOException{
        while(System.nanoTime()<deadlineNs){
            if(!lines.isEmpty())return lines.removeFirst();
            int ms=(int)Math.max(1,Math.min(200,(deadlineNs-System.nanoTime())/1000000L));
            int n=port.read(buf,ms);
            for(int i=0;i<n;i++){
                int c=buf[i]&255;
                if(c=='\n'){
                    if(!overflow)lines.add(pending.toString().trim());
                    pending.setLength(0);overflow=false;
                }else if(c!='\r'){
                    if(pending.length()>=512 || c<32 || c>126)overflow=true;
                    else if(!overflow)pending.append((char)c);
                }
            }
        }
        return lines.pollFirst();
    }
    public void clear()throws IOException{
        pending.setLength(0);lines.clear();overflow=false;
        try{port.purgeHwBuffers(false,true);}catch(UnsupportedOperationException ignored){}
    }
    public void close()throws IOException{port.close();}
}
