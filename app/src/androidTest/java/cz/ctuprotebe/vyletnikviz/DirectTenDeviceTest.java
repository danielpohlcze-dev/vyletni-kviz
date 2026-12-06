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
public class DirectTenDeviceTest {
    @Test public void opensOnlyAfterTenVerifiedIncludingAReserve() throws Exception {
        Context c=ApplicationProvider.getApplicationContext();
        c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
        final String[] prepared={""};
        try(ActivityScenario<MainActivity27> scenario=ActivityScenario.launch(MainActivity27.class)){
            scenario.onActivity(a->{
                try{
                    OnlineRoundDeviceTest.seed(a,"Celá desítka","",MainActivity.CHRISTMAS_CATEGORY,false);
                    a.setSecret("mock-only-no-network");
                    String id=new JSONObject(a.prefs.getString("ai_pending","")).getString("id");
                    JSONArray plan=a.generationPlan();
                    for(int i=0;i<plan.length();i++)plan.getJSONObject(i).put("hard",false);
                    JSONObject context=a.generationContext();
                    JSONArray questions=new JSONArray(), reviews=new JSONArray();
                    for(int i=1;i<=13;i++){
                        questions.put(new JSONObject().put("slot",i).put("question","Co je správně u položky číslo "+i+"?")
                            .put("options",new JSONArray().put("Jedna").put("Dvě").put("Tři").put("Čtyři"))
                            .put("correct",1).put("source",-1).put("evidence",""));
                        reviews.put(new JSONObject().put("slot",i).put("answer",i==3?0:1).put("why","Odpověď je ověřena testem."));
                    }
                    JSONObject batch=new JSONObject().put("request_id",id+"_10_0").put("engine",2)
                        .put("original",plan).put("plan",plan).put("alternatives",new JSONArray().put(1).put(1).put(1))
                        .put("references",new JSONArray()).put("context",new JSONObject().put("used",new JSONArray()))
                        .put("author",new JSONObject().put("pending_result",done("questions",questions)))
                        .put("review",new JSONObject().put("pending_result",done("reviews",reviews)));
                    JSONObject round=OnlineRound.create(id,plan,context,new JSONArray(),true)
                        .put("engine",2).put("batch_end",10).put("batch",batch);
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
            assertFalse("The cached independently verified results must unlock the quiz",prepared[0].isEmpty());
            JSONArray full=new JSONObject(prepared[0]).getJSONObject("result").getJSONArray("questions");
            assertEquals(10,full.length());
            assertEquals("Co je správně u položky číslo 11?",full.getJSONObject(2).getString("question"));
            scenario.onActivity(a->{
                a.openPrepared();assertEquals(10,a.quiz.size());assertTrue(a.cfg.roundId.isEmpty());
            });
        }
    }

    private static JSONObject done(String key,JSONArray values)throws Exception{
        return new JSONObject().put("status","completed").put("output",new JSONArray().put(new JSONObject()
            .put("content",new JSONArray().put(new JSONObject().put("type","output_text")
                .put("text",new JSONObject().put(key,values).toString())))));
    }
}
