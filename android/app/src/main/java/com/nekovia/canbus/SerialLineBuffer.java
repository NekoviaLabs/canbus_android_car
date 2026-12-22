package com.nekovia.canbus;

import java.util.ArrayDeque;

/** ASCII/LF framing, independent of the USB driver and its read timeout. */
final class SerialLineBuffer {
    private final StringBuilder pending=new StringBuilder();
    private final ArrayDeque<String> lines=new ArrayDeque<>();
    private boolean overflow;
    void append(byte[] bytes,int count){
        for(int i=0;i<count;i++){
            int c=bytes[i]&255;
            if(c=='\n'){
                if(!overflow)lines.add(pending.toString().trim());
                pending.setLength(0);overflow=false;
            }else if(c!='\r'){
                if(pending.length()>=512 || c<32 || c>126)overflow=true;
                else if(!overflow)pending.append((char)c);
            }
        }
    }
    String poll(){return lines.pollFirst();}
    void clear(){pending.setLength(0);lines.clear();overflow=false;}
}
