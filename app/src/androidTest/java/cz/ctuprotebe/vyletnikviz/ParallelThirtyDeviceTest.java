package cz.ctuprotebe.vyletnikviz;

import android.content.Context;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ParallelThirtyDeviceTest {
    @Test public void resumeElevenFromDiskIntoACompleteRound() throws Exception {
        Context c=ApplicationProvider.getApplicationContext();
        c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
        final String[] prepared={""}, eleven={""};
        try(ActivityScenario<MainActivity27> scenario=ActivityScenario.launch(MainActivity27.class)){
            scenario.onActivity(a->{
                try {
                    OnlineRoundDeviceTest.seed(a,"Třicet výletních otázek","",MainActivity.CHRISTMAS_CATEGORY,false);
                    a.setSecret("mock-only-no-network");
                    assertFalse(a.getSecret().isEmpty());
                    a.cfg.count=30;
                    String id=new JSONObject(a.prefs.getString("ai_pending","")).getString("id");
                    JSONArray plan=a.generationPlan(), ready=new JSONArray(), lanes=new JSONArray();
                    assertEquals(30,plan.length());
                    for(int i=0;i<11;i++){
                        ready.put(new JSONObject(plan.getJSONObject(i).toString())
                            .put("question","Co je správně u položky číslo "+(i+1)+"?")
                            .put("options",options()).put("correct",1).put("explanation","Odpověď je ověřena testem."));
                    }
                    eleven[0]=ready.toString();
                    JSONObject context=a.generationContext();
                    for(int start=11;start<30;start+=10){
                        JSONArray local=new JSONArray(),mapping=new JSONArray(),questions=new JSONArray(),reviews=new JSONArray();
                        for(int i=start;i<Math.min(start+10,30);i++){
                            int j=local.length()+1;
                            local.put(new JSONObject(plan.getJSONObject(i).toString()).put("slot",j)); mapping.put(i+1);
                            questions.put(new JSONObject().put("slot",j).put("question","Co je správně u položky číslo "+(i+1)+"?")
                                .put("options",options()).put("correct",1).put("source",-1).put("evidence",""));
                            reviews.put(new JSONObject().put("slot",j).put("answer",1).put("why","Odpověď je ověřena testem."));
                        }
                        JSONObject lane=OnlineRound.create(id+"_p"+start,local,context,new JSONArray(),true);
                        lane.put("batch_end",local.length()).put("batch",new JSONObject()
                            .put("request_id",id+"_p"+start+"_cached").put("original",local).put("plan",local).put("references",new JSONArray())
                            .put("context",new JSONObject().put("used",new JSONArray()))
                            .put("author_output",new JSONObject().put("questions",questions))
                            .put("review_output",new JSONObject().put("reviews",reviews)));
                        lanes.put(new JSONObject().put("mapping",mapping).put("round",lane));
                    }
                    JSONObject round=OnlineRound.create(id,plan,context,new JSONArray(),true).put("ready",ready).put("parallel",lanes);
                    assertTrue(a.prefs.edit().putString("round_"+id,round.toString()).commit());
                    a.resumeGeneration();
                    assertNull(a.game);
                    assertFalse(a.prefs.contains("ai_prepared"));
                }catch(Exception e){throw new AssertionError(e);}
            });
            for(int i=0;i<160&&prepared[0].isEmpty();i++){
                scenario.onActivity(a->prepared[0]=a.prefs.getString("ai_prepared",""));
                if(prepared[0].isEmpty())Thread.sleep(50);
            }
            assertFalse(prepared[0].isEmpty());
            JSONArray full=new JSONObject(prepared[0]).getJSONObject("result").getJSONArray("questions");
            JSONArray saved=new JSONArray(eleven[0]);
            assertEquals(30,full.length());
            for(int i=0;i<11;i++)assertEquals(saved.getJSONObject(i).toString(),full.getJSONObject(i).toString());
            for(int i=0;i<30;i++)assertEquals(i+1,full.getJSONObject(i).getInt("slot"));
            scenario.onActivity(a->{
                assertFalse(a.prefs.contains("ai_pending"));
                a.openPrepared();
                assertEquals(30,a.quiz.size());
                assertTrue(a.cfg.roundId.isEmpty());
            });
        }
    }

    private static JSONArray options(){
        return new JSONArray().put("Jedna").put("Dvě").put("Tři").put("Čtyři");
    }
}
