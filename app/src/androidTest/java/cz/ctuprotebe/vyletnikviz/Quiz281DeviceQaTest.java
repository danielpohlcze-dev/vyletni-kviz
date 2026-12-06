package cz.ctuprotebe.vyletnikviz;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

@RunWith(AndroidJUnit4.class)
public class Quiz281DeviceQaTest {
    @Before public void clearOnlyTestInstallation() {
        Context c=ApplicationProvider.getApplicationContext();
        c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void playReopenAndFinishPreparedQuiz() throws Exception {
        try(ActivityScenario<MainActivity27> s=ActivityScenario.launch(MainActivity27.class)) {
            s.onActivity(a->{
                OnlineRoundDeviceTest.seed(a,"Zkušební výlet","",MainActivity.CHRISTMAS_CATEGORY,false);
                a.resumeGeneration();
                assertTrue(a.prefs.contains("ai_prepared"));
                assertFalse(a.prefs.contains("ai_pending"));
            });
            s.onActivity(a->{
                // Invoke the same handler as the dialog button, without emulator window-focus timing.
                a.openPrepared();
                assertNotNull(a.game);
                assertEquals(10,a.quiz.size());
                a.answer(a.quiz.get(0).correct);
                a.next();
            });
            s.recreate();
            s.onActivity(a->{
                a.resume();
                assertEquals(1,a.game.index);
                assertEquals(1.0,a.game.scores[0],.0001);
                for(int i=1;i<10;i++){a.answer(a.quiz.get(i).correct);a.next();}
                assertTrue(a.gameFinished);
                assertFalse(a.prefs.contains("resume"));
                assertTrue(a.prefs.getString("history","").contains("Zkušební výlet"));
            });
        }
    }

    static void tree(View v,StringBuilder out) {
        if(v instanceof TextView) out.append(((TextView)v).getText()).append(" | ");
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) tree(group.getChildAt(i),out);
        }
    }
    @Test public void generateThreeNewQuestionsWithRealFreeBackend() throws Exception {
        long start=SystemClock.elapsedRealtime();
        final String[] prepared={""}, screen={""};
        try(ActivityScenario<MainActivity27> s=ActivityScenario.launch(MainActivity27.class)){
            s.onActivity(a->{
                OnlineRoundDeviceTest.seed(a,"Živý test tří otázek","",MainActivity.CHRISTMAS_CATEGORY,false);
                a.prefs.edit().clear().commit();
                assertTrue("No paid key may be used",a.getSecret().isEmpty());
                a.cfg.count=3;
                a.newGeneration();
            });
            while(SystemClock.elapsedRealtime()-start<100000 && prepared[0].isEmpty()) {
                s.onActivity(a->{
                    prepared[0]=a.prefs.getString("ai_prepared","");
                    StringBuilder ui=new StringBuilder(); tree(a.root,ui);screen[0]=ui.toString();
                });
                if(prepared[0].isEmpty()) Thread.sleep(1000);
            }
            assertFalse("No live questions after "+(SystemClock.elapsedRealtime()-start)+" ms; screen: "+screen[0],prepared[0].isEmpty());
            assertEquals(3,new JSONObject(prepared[0]).getJSONObject("result").getJSONArray("questions").length());
            Log.i("Quiz281QA","Live AppDeploy: three new questions in "+(SystemClock.elapsedRealtime()-start)+" ms");
        }
    }
}
