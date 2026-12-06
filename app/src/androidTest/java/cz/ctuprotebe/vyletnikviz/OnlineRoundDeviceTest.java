package cz.ctuprotebe.vyletnikviz;

import android.content.Context;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OnlineRoundDeviceTest {
    @Before public void clear(){
        Context c=ApplicationProvider.getApplicationContext();c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
    }
    static void seed(MainActivity27 a,String title,String note,String topic,boolean partial) {
        try {
            a.players.clear();
            a.players.add(new MainActivity.Player("Barča","Psychologie",a.PINK));
            a.players.add(new MainActivity.Player("Dominik","Lední hokej",a.BLUE));
            a.cfg=new MainActivity.Config();a.cfg.title=title;a.cfg.note=note;a.cfg.date=a.today();a.cfg.count=10;
            a.cfg.bizarre=false;a.cfg.strong=false;a.cfg.sound=false;a.cfg.cats.add(topic);
            JSONArray plan=a.generationPlan(), ready=new JSONArray(), original=new JSONArray(), relative=new JSONArray(), checked=new JSONArray();
            for(int i=0;i<10;i++){
                JSONObject slot=plan.getJSONObject(i);
                JSONObject q=new JSONObject(slot.toString()).put("question","Kterou možnost zvolí hráč u otázky "+(i+1)+"?")
                        .put("options",new JSONArray().put("Jedna").put("Dvě").put("Tři").put("Čtyři"))
                        .put("correct",i%4).put("explanation","Tato odpověď pochází z testu.");
                if(!partial || i<3 || i>=8){ready.put(q);continue;}
                int local=original.length()+1;original.put(slot);
                JSONObject row=new JSONObject(slot.toString()).put("slot",local).put("assigned_player","Hráč "+local);
                relative.put(row);checked.put(new JSONObject(q.toString()).put("slot",local).put("assigned_player","Hráč "+local));
            }
            String id=MainActivity27.newRequestId();
            JSONObject round=OnlineRound.create(id,plan,a.generationContext(),new JSONArray(),false);
            round.put("ready",ready);
            if(partial)round.put("batch_end",8).put("batch",new JSONObject().put("original",original).put("plan",relative)
                    .put("request_id",id+"_8_0").put("references",new JSONArray()).put("context",new JSONObject().put("used",new JSONArray()))
                    .put("server_result",new JSONObject().put("questions",checked)));
            a.prefs.edit().putString("round_"+id,round.toString()).putString("ai_pending",new JSONObject().put("version",28).put("id",id).toString()).commit();
        } catch(Exception e){throw new AssertionError(e);}
    }

    @Test public void preparesTheWholeRoundBeforePlayingAndRestoresScoresWithoutNetwork()throws Exception{
        try(ActivityScenario<MainActivity27> s=ActivityScenario.launch(MainActivity27.class)){
            s.onActivity(a->{
                seed(a,"Zkouška celé sady","",MainActivity.CHRISTMAS_CATEGORY,true);
                a.resumeGeneration();
                assertNull("Three available questions do not unlock play",a.game);
                assertTrue(a.prefs.contains("ai_pending"));
            });
            final boolean[] done={false};
            for(int i=0;i<120&&!done[0];i++){
                s.onActivity(a->done[0]=a.prefs.contains("ai_prepared"));
                if(!done[0])Thread.sleep(50);
            }
            assertTrue("The whole round should be ready",done[0]);
            s.onActivity(a->{
                assertFalse(a.prefs.contains("ai_pending"));
                assertNull(a.game);
                a.openPrepared();
                assertNotNull(a.game);
                assertEquals(10,a.quiz.size());
                assertEquals(10,a.displayQuestionCount());
                assertTrue("Finished preparation is independent of generation while playing",a.cfg.roundId.isEmpty());
                a.answer(a.quiz.get(0).correct);
                a.next();
            });
            s.recreate();
            s.onActivity(a->{
                a.resume();assertEquals(1,a.game.index);assertEquals(1.0,a.game.scores[0],.0001);
                assertEquals(10,a.quiz.size());assertTrue(a.cfg.roundId.isEmpty());
                for(int i=1;i<10;i++){a.answer(a.quiz.get(i).correct);a.next();}
                assertTrue(a.gameFinished);assertFalse(a.prefs.contains("resume"));
                assertTrue(a.prefs.getString("history","").contains("Zkouška celé sady"));
            });
        }
    }
}
