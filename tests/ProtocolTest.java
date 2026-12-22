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
        boolean boot=false,legacy=false;
        String dropPrefix=null,profileAfterRun="4C520001";
        boolean partialAdc=false,failRead=false;
        String profile="4C520001";
        public void send(String line){
            in.add(line);
            if(dropPrefix!=null&&line.startsWith(dropPrefix))return;
            if(line.equals("HELLO"))out.add(boot?"BOOT F103C8 1":legacy?"APP F103C8 0.2.0":"APP F103C8 0.3.0");
            else if(line.equals("TARGET"))out.add(legacy||boot?"ERR COMMAND":"TARGET F103C8 "+profile);
            else if(line.equals("KEY GET")){
                out.add("CFG 1 1 15 300 100");
                for(int i=0;i<12;i++)out.add("KEY "+i+" 1 "+(i==0?"1 2190 100 1":"0 0 100 0"));
                out.add("OK GET");
            }else if(line.equals("KEY ADC"))out.add(partialAdc?"ADC 2190":"ADC 2190 4095");
            else if(line.equals("KEY SAVE"))out.add("OK SAVE");
            else if(line.equals("BOOT F103C8")){boot=true;out.add("OK RESET");}
            else if(line.equals("RUN")){boot=false;legacy=false;profile=profileAfterRun;out.add("OK");}
            else out.add("OK");
        }
        public String readLine(long deadline)throws IOException{
            if(failRead)throw new IOException("USB disconnected");
            return out.poll();
        }
        public void clear(){out.clear();}
        public void close(){}
    }
    private static byte[] packet(){
        byte[] image=new byte[140];
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putInt(0x20005000).putInt(0x08002009)
            .put(FirmwareImage.PROFILE_MAGIC).putInt(0x4C520001);
        CRC32 crc=new CRC32();crc.update(image);
        return ByteBuffer.allocate(20+image.length).order(ByteOrder.LITTLE_ENDIAN)
            .put(FirmwareImage.MAGIC).putInt(0x4C520001).putInt(image.length).putInt((int)crc.getValue()).put(image).array();
    }
    private interface Checked {void run()throws Exception;}
    private static void expectIo(Checked action)throws Exception{
        try{action.run();throw new AssertionError("Expected IOException");}catch(IOException expected){}
    }
    private static void push(SerialLineBuffer b,String s){
        byte[] bytes=s.getBytes(StandardCharsets.US_ASCII);b.append(bytes,bytes.length);
    }
    private static void framingTests(){
        SerialLineBuffer b=new SerialLineBuffer();
        push(b,"ADC 1024");check(b.poll()==null);
        push(b," 2048\r\nOK\n");check("ADC 1024 2048".equals(b.poll()));check("OK".equals(b.poll()));check(b.poll()==null);
        push(b,"O");b.clear();push(b,"K\n");check("K".equals(b.poll()));
        push(b,"X".repeat(513)+"\nOK\n");check("OK".equals(b.poll()));check(b.poll()==null);
        push(b,"ADC"+(char)1+" 3\nOK\n");check("OK".equals(b.poll()));check(b.poll()==null);
    }
    private static void timeoutTests(FirmwareImage f)throws Exception{
        MockLink missing=new MockLink();SerialClient c=new SerialClient(missing);
        missing.dropPrefix="KEY ADC";
        expectIo(c::adc);
        // A late OK must not satisfy a later unrelated write.
        missing.out.add("OK");int sent=missing.in.size();
        expectIo(()->c.learn(true));check(missing.in.size()==sent);
        missing.dropPrefix=null;c.hello();c.stopLearningIfNeeded();check(c.adc()[0]==2190);
        MockLink partial=new MockLink();partial.partialAdc=true;
        expectIo(()->new SerialClient(partial).adc());
        MockLink broken=new MockLink();broken.failRead=true;SerialClient bad=new SerialClient(broken);
        expectIo(bad::adc);broken.failRead=false;sent=broken.in.size();
        expectIo(()->bad.learn(true));check(broken.in.size()==sent);
        MockLink learning=new MockLink();SerialClient l=new SerialClient(learning);
        learning.dropPrefix="KEY LEARN 1";expectIo(()->l.learn(true));check(l.mayBeLearning());
        learning.dropPrefix=null;l.stopLearningIfNeeded();check(!l.mayBeLearning());
        check(learning.in.contains("KEY LEARN 0"));
        for(String lost:new String[]{"BEGIN","DATA","END","RUN"}){
            MockLink m=new MockLink();m.boot=true;m.dropPrefix=lost;
            ArrayList<Integer> stages=new ArrayList<>();
            expectIo(()->new SerialClient(m).update(f,stages::add,true,null));
            check(!stages.contains(100));
            if(!lost.equals("RUN"))check(!m.in.contains("RUN"));
            if(lost.equals("BEGIN"))check(m.in.stream().noneMatch(x->x.startsWith("DATA")));
            if(lost.equals("DATA"))check(m.in.stream().filter(x->x.startsWith("DATA")).count()==1&&!m.in.contains("END"));
            if(lost.equals("END"))check(!stages.contains(96));
            if(lost.equals("RUN"))check(stages.contains(96)&&!stages.contains(97));
        }
        MockLink changed=new MockLink();changed.boot=true;changed.profileAfterRun="4C520002";
        ArrayList<Integer> stages=new ArrayList<>();
        expectIo(()->new SerialClient(changed).update(f,stages::add,true,null));
        check(stages.contains(99)&&!stages.contains(100));
    }
    private static void descriptorTests(){
        byte[] good=packet();
        byte[] duplicate=good.clone();
        System.arraycopy(FirmwareImage.PROFILE_MAGIC,0,duplicate,duplicate.length-12,8);
        ByteBuffer.wrap(duplicate).order(ByteOrder.LITTLE_ENDIAN).putInt(duplicate.length-4,0x4C520001);
        assertBadDescriptor(duplicate);
        byte[] truncated=good.clone();
        System.arraycopy(FirmwareImage.PROFILE_MAGIC,0,truncated,truncated.length-8,8);
        assertBadDescriptor(truncated);
    }
    private static void assertBadDescriptor(byte[] p){
        CRC32 crc=new CRC32();crc.update(p,FirmwareImage.HEADER,p.length-FirmwareImage.HEADER);
        ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).putInt(16,(int)crc.getValue());
        try{FirmwareImage.parse(p);throw new AssertionError("Ambiguous descriptor accepted");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception {
        framingTests();descriptorTests();
        MockLink mock=new MockLink();SerialClient c=new SerialClient(mock);
        check(c.hello().equals("APP F103C8 0.3.0"));
        KeyProfile p=c.getKeys();check(p.keys[0].center==2190&&p.hold==300);
        check(c.adc()[1]==4095);
        c.learn(true);c.saveKeys(p);
        check(mock.in.contains("KEY GLOBAL 1 15 300 100")&&mock.in.contains("KEY SET 0 1 1 2190 100 1"));
        p.keys[1]=new KeyProfile.Binding(1,2,2200,100,1);
        try{p.validate();throw new AssertionError("Overlap accepted");}catch(IllegalArgumentException expected){}
        byte[] pkg=packet();FirmwareImage f=FirmwareImage.parse(pkg);
        pkg[25]^=1;
        try{FirmwareImage.parse(pkg);throw new AssertionError("Corrupt image accepted");}catch(IllegalArgumentException expected){}
        MockLink wrong=new MockLink();wrong.profile="4C520002";
        try{new SerialClient(wrong).update(f,n->{});throw new AssertionError("Wrong profile accepted");}
        catch(IOException expected){}
        check(wrong.in.stream().noneMatch(s->s.startsWith("BEGIN")||s.startsWith("BOOT F103C8")));
        MockLink legacy=new MockLink();legacy.boot=true;legacy.legacy=true;
        try{new SerialClient(legacy).update(f,n->{});throw new AssertionError("Legacy boot accepted");}
        catch(IOException expected){}
        check(legacy.in.stream().noneMatch(s->s.startsWith("BEGIN")));
        MockLink migrator=new MockLink();migrator.legacy=true;
        check(new SerialClient(migrator).update(f,n->{},true,null).equals("APP F103C8 0.3.0"));
        try{new SerialClient(wrong).update(f,n->{},true,null);throw new AssertionError("Wrong target override accepted");}
        catch(IOException expected){}
        MockLink switching=new MockLink();switching.profile="4C520002";
        check(new SerialClient(switching).update(f,n->{},false,"4C520002").equals("APP F103C8 0.3.0"));
        check(switching.in.stream().anyMatch(x->x.startsWith("BEGIN")));
        MockLink changedDevice=new MockLink();changedDevice.profile="4C520003";
        try{new SerialClient(changedDevice).update(f,n->{},false,"4C520002");throw new AssertionError("Wrong source override");}
        catch(IOException expected){}
        check(changedDevice.in.stream().noneMatch(x->x.startsWith("BEGIN")));
        byte[] mismatch=packet();ByteBuffer.wrap(mismatch).order(ByteOrder.LITTLE_ENDIAN).putInt(8,0x4C520002);
        try{FirmwareImage.parse(mismatch);throw new AssertionError("Wrong header accepted");}
        catch(IllegalArgumentException expected){}
        ArrayList<Integer> progress=new ArrayList<>();
        check(c.update(f,progress::add).equals("APP F103C8 0.3.0"));
        check(mock.in.stream().anyMatch(s->s.startsWith("DATA 80 ")));
        check(progress.get(progress.size()-1)==100);
        check(progress.subList(progress.size()-6,progress.size()).equals(java.util.Arrays.asList(95,96,97,98,99,100)));
        timeoutTests(f);
        System.out.println("Android protocol tests passed");
    }
}
