package cz.ctuprotebe.vyletnikviz;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Run at most three independently reviewed batches before any question can be played. */
final class ParallelRound {
    static boolean eligible(JSONObject round, boolean hasKey) throws Exception {
        return hasKey && "openai".equals(round.optString("provider")) &&
                (round.has("parallel") || (!round.optBoolean("parallel_done") && !round.has("batch") &&
                !round.has("batch_end") &&
                round.getJSONArray("plan").length()-round.getJSONArray("ready").length()>OnlineRound.OPENAI_BATCH));
    }

    static void generate(JSONObject full, OnlineRound.Network net, OnlineRound.Cancellation check,
                         QuizGeneration.Checkpoint save, QuizGeneration.Progress status) throws Exception {
        JSONArray lanes=full.optJSONArray("parallel");
        if(lanes==null) {
            lanes=new JSONArray();
            JSONArray plan=full.getJSONArray("plan"), ready=full.getJSONArray("ready");
            List<JSONObject> todo=new ArrayList<>();
            for(int i=0;i<plan.length();i++) {
                JSONObject slot=plan.getJSONObject(i);
                if(QuizGeneration.findSlot(ready,slot.getInt("slot"))==null) todo.add(slot);
            }
            JSONArray seen=new JSONArray(full.getJSONArray("recent").toString());
            for(int i=0;i<ready.length();i++) seen.put(ready.getJSONObject(i).getString("question"));
            for(int start=0;start<todo.size();start+=OnlineRound.OPENAI_BATCH) {
                JSONArray local=new JSONArray(), mapping=new JSONArray();
                for(int i=start;i<Math.min(todo.size(),start+OnlineRound.OPENAI_BATCH);i++) {
                    JSONObject slot=todo.get(i);
                    mapping.put(slot.getInt("slot"));
                    local.put(new JSONObject(slot.toString()).put("slot",local.length()+1));
                }
                lanes.put(new JSONObject().put("mapping",mapping).put("round",OnlineRound.create(
                    full.getString("id")+"_p"+start,local,full.getJSONObject("context"),seen,true)
                    .put("engine",full.optInt("engine"))));
            }
            full.put("parallel",lanes); save.save();
        }
        final JSONArray journals=lanes;
        int total=full.getJSONArray("plan").length();
        status.show("OpenAI připravuje a kontroluje dávky souběžně…");
        ExecutorService threads=Executors.newFixedThreadPool(Math.min(3,lanes.length()));
        List<Future<?>> work=new ArrayList<>();
        Object lock=new Object();
        try {
            for(int i=0;i<lanes.length();i++) {
                JSONObject lane=lanes.getJSONObject(i);
                JSONObject sub=new JSONObject(lane.getJSONObject("round").toString());
                JSONArray mapping=lane.getJSONArray("mapping");
                boolean done=lane.optBoolean("done");
                if(done) continue;
                work.add(threads.submit(()->{
                    QuizGeneration.Checkpoint sync=()->{
                        synchronized(lock) {
                            lane.put("round",new JSONObject(sub.toString()));
                            save.save();
                        }
                    };
                    // Each lane stores its own provider response IDs and author/review results.
                    // A finishing lane leaves rejected slots for a shared, duplicate-aware repair.
                    check.check();
                    try {
                        OnlineRound.generate(sub,net,sync,ignored->{});
                    } catch(QuizGeneration.QualityException bad) {
                        if(sub.has("batch")) throw bad; // Provider payload failure: preserve phase for resume.
                    }
                    synchronized(lock) {
                        JSONArray ready=full.getJSONArray("ready");
                        int before=ready.length();
                        Set<String> seen=new HashSet<>();
                        JSONArray recent=full.getJSONArray("recent");
                        for(int j=0;j<recent.length();j++) seen.add(ServerQuizClient.normalize(recent.getString(j)));
                        for(int j=0;j<ready.length();j++) seen.add(ServerQuizClient.normalize(ready.getJSONObject(j).getString("question")));
                        JSONArray verified=sub.getJSONArray("ready");
                        for(int j=0;j<verified.length();j++) {
                            JSONObject q=verified.getJSONObject(j);
                            int slot=mapping.getInt(q.getInt("slot")-1);
                            if(QuizGeneration.findSlot(ready,slot)==null && seen.add(ServerQuizClient.normalize(q.getString("question"))))
                                ready.put(new JSONObject(q.toString()).put("slot",slot));
                        }
                        lane.put("round",new JSONObject(sub.toString())).put("done",true);
                        save.save();
                        if(ready.length()>before) status.show("Ověřeno a uloženo: "+ready.length()+"/"+total+".");
                    }
                    return null;
                }));
            }
            Exception failure=null;
            for(Future<?> task:work) {
                try {task.get();}
                catch(ExecutionException e) {
                    if(failure==null) failure=e.getCause() instanceof Exception?(Exception)e.getCause():new IOException("Přípravu otázky se nepodařilo dokončit.",e.getCause());
                }
            }
            if(failure!=null) throw failure;
            if(journals.length()>0) {
                full.remove("parallel");
                full.put("parallel_done",true);
                save.save();
            }
        } finally { threads.shutdownNow(); }
    }
}
