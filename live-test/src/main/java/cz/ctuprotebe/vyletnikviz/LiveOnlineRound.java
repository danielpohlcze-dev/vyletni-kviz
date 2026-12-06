package cz.ctuprotebe.vyletnikviz;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class LiveOnlineRound {
    static long now(){return System.nanoTime();}
    static long ms(long t){return TimeUnit.NANOSECONDS.toMillis(now()-t);}
    public static void main(String[] args) throws Exception {
        String key=System.getenv("OPENAI_API_KEY");
        if(key==null||key.isBlank()){System.out.println("LIVE_SKIP_NO_REPOSITORY_KEY");return;}
        String[] topics={"Vánoční všeobecný přehled","Český jazyk","Příroda","Historie","Zeměpis",
            "Kultura","Hudba","Gastronomie","Věda a technika","Film a televize"};
        JSONArray plan=new JSONArray();
        for(int i=0;i<topics.length;i++)plan.put(new JSONObject().put("slot",i+1).put("requested_topic",topics[i])
            .put("assigned_player","Test").put("hard",false).put("mode","vseobecny"));
        JSONObject r=OnlineRound.create("vk28_latency_probe_284_285",plan,new JSONObject(),new JSONArray(),true);
        AtomicInteger posts=new AtomicInteger();
        long start=now();
        try {
            OnlineRound.generate(r,new OnlineRound.Network() {
                public boolean hasKey(){return true;}
                public JSONArray sources(JSONArray slots,String seed) throws Exception {
                    long t=now();
                    HttpURLConnection c=(HttpURLConnection)new URI("https://vyletni-kviz-api.daniel-pohl.chatgpt.site/api/round-sources").toURL().openConnection();
                    try {
                        c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(3000);c.setReadTimeout(6500);
                        c.setRequestProperty("Content-Type","application/json");
                        byte[] body=new JSONObject().put("slots",slots).put("seed",seed).toString().getBytes(StandardCharsets.UTF_8);
                        c.setFixedLengthStreamingMode(body.length);
                        try(OutputStream o=c.getOutputStream()){o.write(body);}
                        if(c.getResponseCode()!=200)return new JSONArray();
                        try(InputStream in=c.getInputStream()){
                            return new JSONObject(new String(in.readNBytes(65536),StandardCharsets.UTF_8)).getJSONArray("slots");
                        }
                    }catch(IOException|JSONException e){return new JSONArray();}
                    finally{c.disconnect();System.out.println("SOURCES_MS="+ms(t));}
                }
                public JSONObject free(JSONObject job) {throw new IllegalStateException("AppDeploy not used");}
                public JSONObject paid(JSONObject call,JSONObject body)throws Exception {
                    long t=now();
                    String phase=body.getJSONObject("text").getJSONObject("format").getString("name");
                    try{
                        return new OpenAiTransport(key,call,()->{}) {
                            @Override JSONObject http(String method,String url,JSONObject payload)throws Exception {
                                if(ms(start)>100000)throw new InterruptedIOException("Live test time budget reached");
                                if("POST".equals(method)&&posts.incrementAndGet()>2)
                                    throw new InterruptedIOException("Live test request budget reached");
                                return super.http(method,url,payload);
                            }
                        }.call(body);
                    }finally{System.out.println("PHASE="+phase+" MS="+ms(t));}
                }
            },()->{},s->{});
            System.out.println("LIVE_OPENAI_ACCEPTED="+r.getJSONArray("ready").length()+" TOTAL_MS="+ms(start)+" POST_ATTEMPTS="+posts.get());
        } catch(OpenAiTransport.ApiException e) {
            System.out.println("LIVE_OPENAI_HTTP="+e.status+" TOTAL_MS="+ms(start)+" POST_ATTEMPTS="+posts.get());
        } catch(Exception e) {
            System.out.println("LIVE_OPENAI_STOPPED="+e.getClass().getSimpleName()+" ACCEPTED="+r.getJSONArray("ready").length()+" TOTAL_MS="+ms(start)+" POST_ATTEMPTS="+posts.get());
        }
    }
}

// This smoke test is OpenAI-only. Android provider policy is covered separately by app tests.
final class MainActivity27 {
    static boolean isAppDeployCreditLimit(Exception e){return false;}
    static final class BackupProviderMissingException extends IOException {}
}
