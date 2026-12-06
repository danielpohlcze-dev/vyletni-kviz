package cz.ctuprotebe.vyletnikviz;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.*;
import android.content.Context;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ChristmasActivityTest {
 @Before public void reset() {
  Context c=ApplicationProvider.getApplicationContext();
  c.getSharedPreferences("quiz",Context.MODE_PRIVATE).edit().clear().commit();
 }
 @Test public void christmasTenQuestionsAndChronicle() {
  try(ActivityScenario<MainActivity27> scenario=ActivityScenario.launch(MainActivity27.class)) {
   onView(withText("＋  Začít nový výlet")).perform(click());
   onView(withText(MainActivity.CHRISTMAS_CATEGORY)).perform(scrollTo()).check(matches(isNotChecked())).perform(click()).check(matches(isChecked()));
   onView(withText("Zvuky a jemné vibrace")).perform(scrollTo(),click());
   scenario.onActivity(a -> OnlineRoundDeviceTest.seed(a,"Vánoční výlet","",MainActivity.CHRISTMAS_CATEGORY,false));
   onView(withText("Spustit online kvíz")).perform(scrollTo(),click());
   onView(withText("Pokračovat v uloženém")).inRoot(isDialog()).perform(click());
   scenario.onActivity(a->{assertEquals(10,a.quiz.size()); assertFalse(a.cfg.strong); assertFalse(a.cfg.bizarre);});
   for(int i=0;i<10;i++){
    final int index=i;
    scenario.onActivity(a->{assertEquals(index,a.game.index);assertEquals(index%2,a.game.owner);a.answer(a.quiz.get(index).correct);});
    onView(withText(startsWith("PROČ:"))).perform(scrollTo()).check(matches(isDisplayed()));
    onView(withText(i==9?"Zobrazit výsledky":"Další otázka")).perform(scrollTo(),click());
   }
   onView(withText("VÝSLEDKY")).check(matches(isDisplayed()));
   onView(withText("Otevřít kroniku")).perform(scrollTo(),click());
   scenario.onActivity(a->assertFalse(a.prefs.contains("resume")));
  }
 }
 @Test public void christmasTopicIsPassedToBothAiProviders() {
  try(ActivityScenario<MainActivity27> scenario=ActivityScenario.launch(MainActivity27.class)){
   scenario.onActivity(a->{
    try{
     a.cfg=new MainActivity.Config();a.cfg.count=10;a.cfg.cats.add(MainActivity.CHRISTMAS_CATEGORY);a.cfg.strong=false;a.cfg.bizarre=false;
     a.players.add(new MainActivity.Player("Barča","Kultura",a.PINK));a.players.add(new MainActivity.Player("Dominik","Sport",a.BLUE));
     org.json.JSONArray plan=a.generationPlan();
     assertEquals(10,plan.length());
     for(int i=0;i<plan.length();i++)assertEquals(MainActivity.CHRISTMAS_CATEGORY,plan.getJSONObject(i).getString("requested_topic"));
    }catch(Exception e){throw new AssertionError(e);}
   });
  }
 }
}
