package com.nekovia.canbus;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

public final class ProtocolTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static class MockLink implements SerialClient.Link {
        final ArrayDeque<String> out=new ArrayDeque<>();
        final List<String> in=new ArrayList<>();
        boolean boot=false;
        public void send(String line){
            in.add(line);
            if(line.equals("HELLO"))out.add(boot?"BOOT F103C8 1":"APP F103C8 0.2.0");
            else if(line.equals("KEY GET")){
                out.add("CFG 1 1 15 300 100");
                for(int i=0;i<12;i++)out.add("KEY "+i+" 1 "+(i==0?"1 2190 100 1":"0 0 100 0"));
                out.add("OK GET");
            }else if(line.equals("KEY ADC"))out.add("ADC 2190 4095");
            else if(line.equals("KEY SAVE"))out.add("OK SAVE");
            else if(line.equals("BOOT F103C8")){boot=true;out.add("OK RESET");}
            else if(line.equals("RUN")){boot=false;out.add("OK");}
            else out.add("OK");
        }
        public String readLine(long deadline){return out.poll();}
        public void clear(){out.clear();}
        public void close(){}
    }
    private static byte[] packet(){
        byte[] image=new byte[140];
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putInt(0x20005000).putInt(0x08002009);
        CRC32 crc=new CRC32();crc.update(image);
        return ByteBuffer.allocate(16+image.length).order(ByteOrder.LITTLE_ENDIAN)
            .put("CANFW1C8".getBytes(StandardCharsets.US_ASCII)).putInt(image.length).putInt((int)crc.getValue()).put(image).array();
    }
    public static void main(String[] args)throws Exception {
        MockLink mock=new MockLink();SerialClient c=new SerialClient(mock);
        check(c.hello().equals("APP F103C8 0.2.0"));
        KeyProfile p=c.getKeys();check(p.keys[0].center==2190&&p.hold==300);
        check(c.adc()[1]==4095);
        c.learn(true);c.saveKeys(p);
        check(mock.in.contains("KEY GLOBAL 1 15 300 100")&&mock.in.contains("KEY SET 0 1 1 2190 100 1"));
        p.keys[1]=new KeyProfile.Binding(1,2,2200,100,1);
        try{p.validate();throw new AssertionError("Overlap accepted");}catch(IllegalArgumentException expected){}
        byte[] pkg=packet();FirmwareImage f=FirmwareImage.parse(pkg);
        pkg[25]^=1;
        try{FirmwareImage.parse(pkg);throw new AssertionError("Corrupt image accepted");}catch(IllegalArgumentException expected){}
        ArrayList<Integer> progress=new ArrayList<>();
        check(c.update(f,progress::add).equals("APP F103C8 0.2.0"));
        check(mock.in.stream().anyMatch(s->s.startsWith("DATA 80 ")));
        check(progress.get(progress.size()-1)==100);
        System.out.println("Android protocol tests passed");
    }
}
