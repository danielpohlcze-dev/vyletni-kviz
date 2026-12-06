package cz.ctuprotebe.vyletnikviz;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Prepares and verifies the whole quiz before handing it to the existing game UI. */
final class OnlinePlay {
    static final String SOURCES="https://vyletni-kviz-api.daniel-pohl.chatgpt.site/api/round-sources";
    static final long SLOW_START_MS=25000;
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private final MainActivity27 a;
    private volatile long epoch;
    private String active="";
    private boolean busy, waiting, first;
    private Exception lastError;
    private TextView progress, countView;
    private long fetchSerial;
    private boolean slow;

    OnlinePlay(MainActivity27 activity){a=activity;}

    void leave(){
        epoch++; active=""; busy=false; waiting=false; first=false; lastError=null; progress=null; countView=null; slow=false;
    }

    boolean atWaitScreen(){return waiting;}

    private JSONObject read(String id) throws JSONException {
        return new JSONObject(a.prefs.getString("round_"+id,""));
    }

    private void write(String id,JSONObject round) throws IOException {
        if(!a.prefs.edit().putString("round_"+id,round.toString()).commit())
            throw new IOException("V telefonu se nepodařilo uložit průběh přípravy.");
    }

    void begin(){
        try {
            leave();
            String id=MainActivity27.newRequestId();
            JSONArray recent=recent();
            JSONObject round=OnlineRound.create(id,a.generationPlan(),a.generationContext(),recent,
                    !a.getSecret().isEmpty() && a.prefs.getBoolean("direct_first",true));
            JSONObject pending=new JSONObject().put("version",28).put("id",id);
            if(!a.prefs.edit().putString("round_"+id,round.toString()).putString("ai_pending",pending.toString()).commit())
                throw new IOException();
            resumeFirst(id);
        } catch(Exception e){a.toast("Přípravu nelze uložit do telefonu.");}
    }

    private JSONArray recent() throws JSONException {
        Set<String> titles=new LinkedHashSet<>();
        JSONArray trips=new JSONArray(a.prefs.getString("history","[]"));
        for(int i=Math.min(4,trips.length())-1;i>=0;i--){
            JSONObject trip=trips.optJSONObject(i);
            if(trip!=null) addTitles(titles,trip.optJSONArray("questions"));
        }
        JSONArray prior=new JSONArray(a.prefs.getString("online_recent","[]"));
        for(int i=0;i<prior.length();i++) titles.add(prior.getString(i));
        return tail(titles);
    }

    private static void addTitles(Set<String> titles,JSONArray questions) {
        for(int i=0;questions!=null && i<questions.length();i++) {
            JSONObject q=questions.optJSONObject(i);
            if(q!=null && !q.optString("question").isEmpty()) titles.add(q.optString("question"));
        }
    }

    static JSONArray tail(Set<String> titles) {
        ArrayList<String> list=new ArrayList<>(titles);
        return new JSONArray(list.subList(Math.max(0,list.size()-96),list.size()));
    }

    void resumeFirst(String id) throws Exception {
        leave();
        JSONObject round=read(id);
        a.restoreGenerationContext(round.getJSONObject("context")); a.cfg.roundId=id;
        active=id; first=true; waiting=true;
        JSONArray ready=OnlineRound.playable(round);
        if(ready.length()>0){deliver(round);return;}
        showWaiting(); fetch();
    }

    void onQuestion(){
        if(a.cfg.roundId.isEmpty()) return;
        String id=a.cfg.roundId;
        if(!id.equals(active)) {
            leave(); active=id;
            // A response may have arrived after a pause or process death.
            try {
                JSONArray available=OnlineRound.playable(read(id));
                if(available.length()>a.quiz.size()) {
                    a.parse(new JSONObject().put("questions",available));a.specials();a.saveResume();
                }
            } catch(Exception ignored) { /* Fully downloaded older games can still finish. */ }
        }
        if(a.quiz.size()<a.cfg.count && a.quiz.size()-a.game.index<=3 && lastError==null && !busy) fetch();
    }

    boolean waitForNext(){
        if(a.cfg.roundId.isEmpty() || a.game==null || !a.game.answered || a.game.index+1<a.quiz.size() || a.quiz.size()>=a.cfg.count) return false;
        waiting=true; showWaiting();
        if(lastError!=null) showError(lastError); else fetch();
        return true;
    }

    private void showWaiting(){
        a.base(); a.title(first?"PŘIPRAVUJI CELÝ KVÍZ":"CHYSTÁM DALŠÍ OTÁZKY",a.cfg.title+" • "+a.cfg.count+" otázek");
        if(first){
            int done=0;try{done=read(active).getJSONArray("ready").length();}catch(Exception ignored){}
            String count="Ověřeno a uloženo: "+done+"/"+a.cfg.count+".";
            if(a.cfg.count-done==1)count+=" Doplňuji poslední otázku.";
            countView=a.tv(count+" Hra začne, až budou hotové všechny otázky.",18,true);
            a.root.addView(countView);
        }
        progress=a.tv(first?"Připravuji další dávku otázek…":"Čekám na ověření dalších odpovědí…",18,true);
        a.root.addView(progress);
        Button pause=a.secondary("Uložit a pokračovat později");pause.setOnClickListener(v->a.home());a.root.addView(pause);
    }

    private void fetch(){
        if(busy || active.isEmpty()) return;
        busy=true;lastError=null;slow=false;
        final String id=active, key=a.getSecret();final long ticket=epoch, serial=++fetchSerial;final boolean preparing=first;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            if(ticket!=epoch||serial!=fetchSerial||!busy||a.isDestroyed())return;
            slow=true;
            if(waiting&&progress!=null)progress.setText(slowMessage(key.isEmpty()));
        },SLOW_START_MS);
        WORKER.execute(()->{
            if(ticket!=epoch) return;
            try {
                JSONObject round=read(id);
                QuizGeneration.Checkpoint save=()->write(id,round);
                QuizGeneration.Progress status=s->a.runOnUiThread(()->{
                    if(ticket!=epoch || a.isDestroyed())return;
                    if(s.startsWith("Ověřeno a uloženo:") && first && countView!=null) {
                        countView.setText(s+" Hra začne, až budou hotové všechny otázky.");
                        if(progress!=null)progress.setText("OpenAI dokončuje zbývající otázky…");
                    } else if(progress!=null&&!slow)progress.setText(s);
                    if(s.startsWith("Přepínám na OpenAI")) a.toast(s);
                });
                int before=firstOnDisk(a,id);
                // Opening the app again can queue behind a previous request that already completed.
                if(preparing || OnlineRound.playable(round).length()<=before) {
                    final boolean parallel=preparing && ParallelRound.eligible(round,!key.isEmpty());
                    OnlineRound.Network network=new OnlineRound.Network(){
                        void check() throws InterruptedIOException{
                            if(ticket!=epoch)throw new InterruptedIOException("Příprava je pozastavená.");
                        }
                        public boolean hasKey(){return !key.isEmpty();}
                        public JSONArray sources(JSONArray slots,String seed) throws Exception{
                            check();return loadSources(slots,seed);
                        }
                        public JSONObject free(JSONObject job) throws Exception{
                            check();return new ServerQuizClient(job,save::save,status::show).generate();
                        }
                        public JSONObject paid(JSONObject call,JSONObject body) throws Exception{
                            return paidWithCheckpoint(call,body,save);
                        }
                        public JSONObject paidWithCheckpoint(JSONObject call,JSONObject body,QuizGeneration.Checkpoint phaseSave) throws Exception{
                            check();return new OpenAiTransport(key,call,phaseSave,parallel ? ignored->{} : status) {
                                @Override void waitForPoll(long ms) throws InterruptedException, InterruptedIOException {
                                    check();super.waitForPoll(ms);check();
                                }
                            }.call(body);
                        }
                    };
                    if(parallel) {
                        ParallelRound.generate(round,network,()->{
                            if(ticket!=epoch)throw new InterruptedIOException("Příprava je pozastavená.");
                        },save,status);
                        if(round.getJSONArray("ready").length()==0) OnlineRound.generate(round,network,save,status);
                    } else OnlineRound.generate(round,network,save,status);
                }
                a.runOnUiThread(()->{
                    if(ticket!=epoch || a.isDestroyed())return;
                    busy=false;
                    try { deliver(round); } catch(Exception e){ lastError=e;if(waiting)showError(e); }
                });
            } catch(Exception e) {
                a.runOnUiThread(()->{
                    if(ticket!=epoch || a.isDestroyed())return;
                    busy=false;lastError=e;
                    if(waiting)showError(e);
                });
            }
        });
    }

    private static int firstOnDisk(MainActivity27 a,String id){
        try {
            JSONObject game=new JSONObject(a.prefs.getString("resume","{}"));
            return id.equals(game.getJSONObject("config").optString("roundId"))?game.getJSONArray("questions").length():0;
        } catch(Exception e){return 0;}
    }

    private void deliver(JSONObject round) throws Exception {
        JSONArray qs=OnlineRound.playable(round);
        if(qs.length()==0 && (!first || round.getJSONArray("ready").length()==0))
            throw new IOException("Server zatím nevrátil ověřenou otázku.");
        Set<String> seen=new LinkedHashSet<>();
        JSONArray old=new JSONArray(a.prefs.getString("online_recent","[]"));
        for(int i=0;i<old.length();i++)seen.add(old.getString(i));
        addTitles(seen,round.getJSONArray("ready"));
        a.prefs.edit().putString("online_recent",tail(seen).toString()).apply();
        if(first){
            if(qs.length()<round.getJSONArray("plan").length()){
                showWaiting();
                fetch();
            }else{
                a.storePrepared(new JSONObject().put("questions",qs),round.getJSONObject("context"),active);
            }
            return;
        }
        a.parse(new JSONObject().put("questions",qs));a.cfg.personalized=true;a.specials();
        boolean advance=waiting;
        first=false;waiting=false;progress=null;lastError=null;
        if(advance){ a.advanceReady(); } else a.saveResume();
    }

    static String slowMessage(boolean noOpenAiKey) {
        return "Server zatím nedodal ověřené otázky. Zadání je uložené. Můžeš počkat nebo pokračovat později."
                +(noOpenAiKey?" Pokud se to opakuje, zkontroluj v Připojení k AI možnost zálohy přes OpenAI.":"");
    }

    private void showError(Exception e) {
        String message=e instanceof MainActivity27.BackupProviderMissingException ? "V Připojení k AI nastav klíč OpenAI. Pak můžeš navázat."
                : e instanceof OpenAiTransport.ApiException ? e.getMessage()
                : e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException ?
                "Nepodařilo se spojit s AI serverem ani po opakovaných pokusech. Wi-Fi může fungovat normálně. Hotové otázky zůstávají uložené; pokračování naváže na rozpracovanou úlohu."
                : e instanceof java.net.SocketTimeoutException ? "AI server nestihl odpovědět. Hotové otázky zůstávají uložené; pokračování naváže na uloženou přípravu."
                : e instanceof ServerQuizClient.ServerException || e instanceof QuizGeneration.QualityException || e instanceof IOException ?
                e.getMessage() : "Data od poskytovatele se nepodařilo načíst. Můžete přípravu zopakovat.";
        if(progress!=null)progress.setText("Zadání je uložené. "+message);
        new AlertDialog.Builder(a).setTitle("Příprava čeká").setMessage(message)
                .setPositiveButton("Pokračovat", (d,w)->{lastError=null;showWaiting();fetch();})
                .setNeutralButton("Připojení k AI",(d,w)->a.connection())
                .setNegativeButton("Hlavní nabídka",(d,w)->a.home()).show();
    }

    static JSONArray loadSources(JSONArray slots,String seed) throws JSONException {
        JSONArray empty=new JSONArray();
        HttpURLConnection connection=null;
        try {
            connection=(HttpURLConnection)new URL(SOURCES).openConnection();
            connection.setConnectTimeout(3000);connection.setReadTimeout(6500);
            connection.setRequestMethod("POST");connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Content-Type","application/json");connection.setDoOutput(true);
            byte[] payload=new JSONObject().put("slots",slots).put("seed",seed).toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try(OutputStream out=connection.getOutputStream()){out.write(payload);}
            if(connection.getResponseCode()!=200)return empty;
            try(InputStream input=connection.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=input.read(buffer))!=-1){if(out.size()+n>65536)return empty;out.write(buffer,0,n);}
                JSONArray result=new JSONObject(out.toString("UTF-8")).getJSONArray("slots");
                if(result.length()!=slots.length())return empty;
                for(int i=0;i<result.length();i++) {
                    JSONObject row=result.getJSONObject(i);
                    if(row.optInt("slot")!=i+1 || !slots.getJSONObject(i).getString("topic").equals(row.optString("topic")))return empty;
                }
                return result;
            }
        } catch(IOException | JSONException failure){ return empty; }
        finally { if(connection!=null)connection.disconnect(); }
    }
}
