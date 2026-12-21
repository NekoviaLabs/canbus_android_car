package com.nekovia.canbus;
import java.io.IOException;
import org.json.*;
public final class ReleaseTest{
    static final String TAG="v0.3.0-beta.1";
    static JSONObject asset(String name)throws Exception{
        return new JSONObject().put("name",name).put("state","uploaded").put("size",1000)
            .put("digest","sha256:"+"a".repeat(64))
            .put("browser_download_url","https://github.com/"+ReleasePolicy.REPO+"/releases/download/"+TAG+"/"+name);
    }
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        JSONArray assets=new JSONArray()
            .put(asset("Nekovia-CANBUS-22-0.2.0-beta.3.apk"))
            .put(asset("Nekovia-CANBUS-F103C8-4C520002-9.0.0.canfw"))
            .put(asset("Nekovia-CANBUS-F103C8-4C520001-0.3.0.canfw"))
            .put(asset("Nekovia-CANBUS-F103C8-4C520001-0.2.0.canfw"))
            .put(asset("Nekovia-CANBUS-99-9.0.0.apk").put("browser_download_url","https://evil.example/x"))
            .put(asset("Nekovia-CANBUS-F103C8-4C520001-8.0.0.canfw").put("digest",""));
        JSONArray releases=new JSONArray().put(new JSONObject().put("draft",false).put("tag_name",TAG).put("assets",assets));
        check(ReleaseClient.select(releases,21,null,null).code==22);
        check(ReleaseClient.select(releases,22,null,null)==null);
        check(ReleaseClient.select(releases,0,"4C520001","0.2.0").version.equals("0.3.0"));
        check(ReleaseClient.select(releases,0,"4C520003",null)==null);
        check(ReleaseClient.select(releases,0,"4C520001","0.3.0")==null);
        check(ReleasePolicy.compare("1.10.0","1.2.0")>0);
        try{ReleasePolicy.redirect(java.net.URI.create("https://github.com/x"),"https://evil.example/foo");throw new AssertionError();}
        catch(IOException expected){}
        System.out.println("Release selection and profile tests passed");
    }
}
