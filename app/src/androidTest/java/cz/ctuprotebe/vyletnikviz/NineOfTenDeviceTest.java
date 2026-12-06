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
public class NineOfTenDeviceTest {
    @Test public void repairsOnlyMissingFirstSlotAndUnlocksPlayAtTen() throws Exception {
        Context c=ApplicationProvider.getApplicationContext();
        c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
        final JSONArray[] kept={null};
        final String[] prepared={""};
        try(ActivityScenario<MainActivity27> s=ActivityScenario.launch(MainActivity27.class)){
            s.onActivity(a->{
                try{
                    OnlineRoundDeviceTest.seed(a,"Devět uložených","",MainActivity.CHRISTMAS_CATEGORY,false);
                    JSONObject pending=new JSONObject(a.prefs.getString("ai_pending",""));
                    String id=pending.getString("id");
                    JSONObject round=new JSONObject(a.prefs.getString("round_"+id,""));
                    JSONArray ready=round.getJSONArray("ready");
                    JSONObject first=ready.getJSONObject(0);
                    kept[0]=new JSONArray();
                    for(int i=1;i<10;i++)kept[0].put(ready.getJSONObject(i));
                    JSONObject slot=round.getJSONArray("plan").getJSONObject(0);
                    JSONObject local=new JSONObject(slot.toString()).put("assigned_player","Hráč 1");
                    JSONObject replacement=new JSONObject(first.toString()).put("assigned_player","Hráč 1")
                        .put("question","Jakou možnost patří vybrat u první otázky?");
                    round.put("ready",kept[0]).put("batch_end",10).put("batch",new JSONObject()
                        .put("request_id",id+"_repair_one").put("references",new JSONArray())
                        .put("original",new JSONArray().put(slot)).put("plan",new JSONArray().put(local))
                        .put("server_result",new JSONObject().put("questions",new JSONArray().put(replacement))));
                    assertTrue(a.prefs.edit().putString("round_"+id,round.toString()).commit());
                    a.resumeGeneration();
                    assertNull(a.game);
                    assertFalse(a.prefs.contains("ai_prepared"));
                }catch(Exception e){throw new AssertionError(e);}
            });
            for(int i=0;i<120&&prepared[0].isEmpty();i++){
                s.onActivity(a->prepared[0]=a.prefs.getString("ai_prepared",""));
                if(prepared[0].isEmpty())Thread.sleep(50);
            }
            assertFalse("The cached sole replacement should complete the quiz",prepared[0].isEmpty());
            JSONArray full=new JSONObject(prepared[0]).getJSONObject("result").getJSONArray("questions");
            assertEquals(10,full.length());
            assertEquals("Jakou možnost patří vybrat u první otázky?",full.getJSONObject(0).getString("question"));
            for(int i=1;i<10;i++)assertEquals(kept[0].getJSONObject(i-1).toString(),full.getJSONObject(i).toString());
            s.onActivity(a->{
                assertFalse(a.prefs.contains("ai_pending"));
                a.openPrepared();
                assertEquals(10,a.quiz.size());
                assertTrue(a.cfg.roundId.isEmpty());
            });
        }
    }
}
