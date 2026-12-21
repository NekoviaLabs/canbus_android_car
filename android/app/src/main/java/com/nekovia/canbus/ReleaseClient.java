package com.nekovia.canbus;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import org.json.*;

final class ReleaseClient {
    static final class Item {
        final String name,version,profile,sha; final long code,size; final URI url;
        Item(String name,String version,String profile,long code,long size,String sha,URI url){
            this.name=name;this.version=version;this.profile=profile;this.code=code;this.size=size;this.sha=sha;this.url=url;
        }
    }
    private static HttpURLConnection open(URI uri,String accept)throws IOException{
        HttpURLConnection c=(HttpURLConnection)uri.toURL().openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(15000);
        c.setRequestProperty("Accept",accept);c.setRequestProperty("User-Agent","Nekovia-CANBUS");
        return c;
    }
    private static JSONArray releases()throws Exception{
        HttpURLConnection c=open(URI.create(ReleasePolicy.API),"application/vnd.github+json");
        try{
            if(c.getResponseCode()!=200)throw new IOException("GitHub: HTTP "+c.getResponseCode());
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("Слишком большой список релизов");out.write(b,0,n);}
                return new JSONArray(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{c.disconnect();}
    }
    static Item checkApp(long installed)throws Exception{return select(releases(),installed,null,null);}
    static Item checkFirmware(String profile,String current)throws Exception{return select(releases(),0,profile,current);}
    static Item select(JSONArray list,long installed,String profile,String current)throws Exception {
        Item best=null;
        for(int i=0;i<list.length();i++){
            JSONObject r=list.getJSONObject(i);
            if(r.optBoolean("draft",true))continue;
            String tag=r.optString("tag_name");
            JSONArray assets=r.optJSONArray("assets");if(assets==null)continue;
            for(int j=0;j<assets.length();j++){
                JSONObject a=assets.getJSONObject(j);String name=a.optString("name");
                if(!"uploaded".equals(a.optString("state")))continue;
                Matcher m=(profile==null?ReleasePolicy.APK:ReleasePolicy.FW).matcher(name);
                if(!m.matches())continue;
                long code=0;String version=m.group(2);
                if(profile==null){
                    code=Long.parseLong(m.group(1));if(code<=installed||code>Integer.MAX_VALUE||best!=null&&code<=best.code)continue;
                }else{
                    if(!profile.equals(m.group(1))||current!=null&&ReleasePolicy.compare(version,current)<=0||
                        best!=null&&ReleasePolicy.compare(version,best.version)<=0)continue;
                }
                long size=a.optLong("size",-1);
                if(size<=0||size>(profile==null?ReleasePolicy.APK_LIMIT:FirmwareImage.HEADER+FirmwareImage.CAPACITY))continue;
                try{
                    best=new Item(name,version,profile,code,size,ReleasePolicy.digest(a.optString("digest")),
                        ReleasePolicy.asset(tag,name,a.optString("browser_download_url")));
                }catch(IOException ignored){/* Incomplete or untrusted metadata is not an update. */}
            }
        }
        return best;
    }
    static void download(Item item,OutputStream out)throws Exception{
        URI url=item.url;
        for(int hop=0;hop<4;hop++){
            HttpURLConnection c=open(url,"application/octet-stream");
            try{
                int status=c.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    url=ReleasePolicy.redirect(url,c.getHeaderField("Location"));continue;
                }
                if(status!=200)throw new IOException("Загрузка: HTTP "+status);
                long len=c.getContentLength();
                if(len>=0&&len!=item.size)throw new IOException("Не совпадает размер файла");
                MessageDigest digest=MessageDigest.getInstance("SHA-256");long total=0;
                try(InputStream in=c.getInputStream()){
                    byte[] b=new byte[32768];int n;
                    while((n=in.read(b))!=-1){total+=n;if(total>item.size)throw new IOException("Превышен размер файла");digest.update(b,0,n);out.write(b,0,n);}
                }
                StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.US,"%02x",b&255));
                if(total!=item.size||!item.sha.contentEquals(hash))throw new IOException("Не совпадает контрольная сумма SHA-256");
                return;
            }finally{c.disconnect();}
        }
        throw new IOException("Слишком много перенаправлений");
    }
}
