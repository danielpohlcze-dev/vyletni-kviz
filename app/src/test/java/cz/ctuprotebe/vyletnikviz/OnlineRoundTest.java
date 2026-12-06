package cz.ctuprotebe.vyletnikviz;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.net.SocketTimeoutException;
import java.util.*;
import static org.junit.Assert.*;

public class OnlineRoundTest {
    private static JSONObject round(int n,boolean paid) throws Exception {
        JSONArray plan=new JSONArray();
        for(int i=1;i<=n;i++) plan.put(new JSONObject().put("slot",i).put("requested_topic","Téma "+i)
                .put("hard",i%2==0).put("assigned_player","Soukromé jméno").put("mode","vseobecny"));
        return OnlineRound.create("vk28_0123456789abcdef",plan,new JSONObject().put("note","soukromá poznámka"),new JSONArray(),paid);
    }
    private static JSONArray options(){return new JSONArray(Arrays.asList("První","Druhá","Třetí","Čtvrtá"));}
    private static JSONObject envelope(String key,JSONArray values)throws Exception{
        JSONObject text=new JSONObject().put("type","output_text").put("text",new JSONObject().put(key,values).toString());
        return new JSONObject().put("status","completed").put("output",new JSONArray().put(new JSONObject().put("content",new JSONArray().put(text))));
    }

    static class Network implements OnlineRound.Network {
        final List<Integer> batches=new ArrayList<>();
        final Set<String> tokens=new HashSet<>();
        int drafts,reviews,freeCalls, badSlotOnce;
        boolean freeLimit, freeTimeout, paidKey=true, disconnectReview, wrongEvidence;
        public boolean hasKey(){return paidKey;}
        public JSONArray sources(JSONArray slots,String seed)throws Exception{
            batches.add(slots.length());
            JSONArray rows=new JSONArray();
            for(int i=0;i<slots.length();i++){
                JSONObject s=slots.getJSONObject(i);
                assertEquals(2,s.length()); assertEquals(i+1,s.getInt("slot"));
                rows.put(new JSONObject().put("slot",i+1).put("topic",s.getString("topic"))
                        .put("sources",new JSONArray().put(new JSONObject().put("title","Český článek").put("extract","Toto je přesný úryvek ze zdroje.").put("url","https://cs.wikipedia.org/wiki/Test"))));
            }return rows;
        }
        public JSONObject paid(JSONObject call,JSONObject body)throws Exception{
            assertFalse(body.has("tools")); assertEquals("none",body.getJSONObject("reasoning").getString("effort"));
            assertFalse(body.toString().contains("soukromá poznámka")); assertFalse(body.toString().contains("Soukromé jméno"));
            tokens.add(call.getString("call_token"));
            JSONObject input=new JSONObject(body.getString("input")); JSONArray out=new JSONArray();
            if(input.has("slots")){
                drafts++;JSONArray slots=input.getJSONArray("slots");
                for(int i=0;i<slots.length();i++){
                    JSONObject s=slots.getJSONObject(i);
                    out.put(new JSONObject().put("slot",i+1).put("question","Co označuje "+s.getString("topic")+"?")
                            .put("options",options()).put("correct",1).put("source",0).put("evidence",wrongEvidence?"vymyšlený údaj":"přesný úryvek"));
                }
                return envelope("questions",out);
            }
            reviews++;
            if(disconnectReview){disconnectReview=false;throw new SocketTimeoutException();}
            JSONArray ques=input.getJSONArray("items");
            for(int i=0;i<ques.length();i++){
                JSONObject q=ques.getJSONObject(i);
                assertFalse(q.has("correct"));assertFalse(q.has("explanation"));assertFalse(q.has("evidence"));
                int vote=q.getInt("slot")==badSlotOnce && reviews==1?0:1;
                out.put(new JSONObject().put("slot",q.getInt("slot")).put("answer",vote).put("why","Podklad vysvětluje správnou možnost."));
            }
            return envelope("reviews",out);
        }
        public JSONObject free(JSONObject job)throws Exception{
            freeCalls++;
            if(freeTimeout) throw new SocketTimeoutException();
            if(freeLimit) throw new ServerQuizClient.ServerException(429,"ai_usage_limit_exceeded","limit");
            assertFalse(job.getJSONObject("context").toString().contains("soukromá poznámka"));
            JSONArray out=new JSONArray(), slots=job.getJSONArray("plan");
            for(int i=0;i<slots.length();i++) out.put(new JSONObject().put("slot",i+1)
                    .put("question","Co označuje "+slots.getJSONObject(i).getString("requested_topic")+"?")
                    .put("options",options()).put("correct",0).put("explanation","Vysvětlení jednoznačné odpovědi."));
            return new JSONObject().put("questions",out);
        }
    }

    private static void run(JSONObject r,Network n)throws Exception {OnlineRound.generate(r,n,()->{},s->{});}

    @Test public void openAiUsesOneAuthorAndOneReviewPerTenQuestions()throws Exception{
        JSONObject r=round(30,true);Network n=new Network();
        run(r,n);assertEquals(10,OnlineRound.playable(r).length());assertEquals(1,n.drafts);assertEquals(1,n.reviews);
        while(OnlineRound.playable(r).length()<30) run(r,n);
        assertEquals(Arrays.asList(10,10,10),n.batches);
        for(int i=0;i<30;i++){
            JSONObject q=OnlineRound.playable(r).getJSONObject(i);assertEquals("Téma "+(i+1),q.getString("requested_topic"));
            assertEquals(i%2==1,q.getBoolean("hard"));assertEquals("Soukromé jméno",q.getString("assigned_player"));
            assertEquals(1,q.getJSONArray("sources").length());
        }assertEquals(6,n.tokens.size());
    }
    @Test public void interruptionDuringReviewRetainsAuthoredBatch()throws Exception{
        JSONObject r=round(10,true);Network n=new Network();n.disconnectReview=true;
        assertThrows(SocketTimeoutException.class,()->run(r,n));
        JSONObject restored=new JSONObject(r.toString());run(restored,n);
        assertEquals(1,n.drafts);assertEquals(1,n.batches.size());assertEquals(2,n.tokens.size());
        assertEquals(10,OnlineRound.playable(restored).length());
    }
    @Test public void rejectedMiddleSlotDoesNotRegenerateNeighbors()throws Exception{
        JSONObject r=round(10,true);Network n=new Network();n.badSlotOnce=2;
        run(r,n);assertEquals(9,r.getJSONArray("ready").length());assertEquals(1,OnlineRound.playable(r).length());
        run(r,n);assertEquals(Arrays.asList(10,1),n.batches);assertEquals(10,OnlineRound.playable(r).length());
    }
    @Test public void missingFirstQuestionDoesNotDiscardTheOtherNine()throws Exception{
        JSONObject r=round(10,true);Network n=new Network();n.badSlotOnce=1;
        run(r,n);assertEquals(9,r.getJSONArray("ready").length());assertEquals(0,OnlineRound.playable(r).length());
        JSONObject saved=new JSONObject(r.toString());
        run(saved,n);assertEquals(Arrays.asList(10,1),n.batches);
        JSONArray result=OnlineRound.playable(saved);
        assertEquals(10,result.length());
        for(int i=1;i<10;i++)assertEquals(r.getJSONArray("ready").getJSONObject(i-1).toString(),result.getJSONObject(i).toString());
    }
    @Test public void freeLimitSwitchesOnceAndKeepsSameKey()throws Exception{
        JSONObject r=round(10,false);Network n=new Network();n.freeLimit=true;
        run(r,n);run(r,n);assertEquals(1,n.freeCalls);assertEquals(2,n.drafts);assertEquals("openai",r.getString("provider"));
    }
    @Test public void slowAppDeploySwitchesOnceAndKeepsQuestionsAndProvider()throws Exception{
        JSONObject r=round(8,false);Network n=new Network();n.freeTimeout=true;
        List<String> statuses=new ArrayList<>();
        OnlineRound.generate(r,n,()->{},statuses::add);
        assertEquals(1,n.freeCalls);assertEquals(3,OnlineRound.playable(r).length());
        assertTrue(statuses.contains("Přepínám na OpenAI…"));
        JSONObject saved=new JSONObject(r.toString());run(saved,n);
        assertEquals(1,n.freeCalls);assertEquals(8,OnlineRound.playable(saved).length());
    }
    @Test public void successfulFreeServiceDoesNotCallPaidProvider()throws Exception{
        JSONObject r=round(10,false);Network n=new Network();run(r,n);assertEquals(1,n.freeCalls);assertEquals(0,n.drafts);
        assertEquals(3,OnlineRound.playable(r).length());
    }
    @Test public void quotaWithoutKeyDoesNotGenerateOrDiscardProgress()throws Exception{
        JSONObject r=round(10,false);Network n=new Network();n.freeLimit=true;n.paidKey=false;
        assertThrows(MainActivity27.BackupProviderMissingException.class,()->run(r,n));assertEquals(0,n.drafts);assertTrue(r.has("batch"));
        n.paidKey=true;run(r,n);assertEquals(3,OnlineRound.playable(r).length());
    }
    @Test public void unsupportedSourcesAreRejectedWithBoundedRepair()throws Exception{
        JSONObject r=round(3,true);Network n=new Network();n.wrongEvidence=true;
        assertThrows(QuizGeneration.QualityException.class,()->run(r,n));assertEquals(0,OnlineRound.playable(r).length());
        assertEquals(2,n.drafts);assertEquals(2,n.reviews);
    }
    @Test public void duplicatesAcrossTripsNeverBecomePlayable()throws Exception{
        JSONObject r=round(3,true);r.getJSONArray("recent").put("Co označuje Téma 1?");Network n=new Network();
        run(r,n);assertEquals(2,r.getJSONArray("ready").length());
        assertThrows(QuizGeneration.QualityException.class,()->run(r,n));
        assertEquals(2,r.getJSONArray("ready").length());
        assertEquals(0,OnlineRound.playable(r).length());assertEquals(Arrays.asList(3,1,1),n.batches);
    }
    @Test public void checkedLongFreeAnswerUsesCompleteClauseOrShortAnswer(){
        String whale="Plejtvák obrovský je největším žijícím savcem i živočichem na světě; žralok obrovský je sice velký, ale patří mezi paryby.";
        assertEquals("Plejtvák obrovský je největším žijícím savcem i živočichem na světě.",OnlineRound.shortFreeExplanation(whale,"Plejtvák obrovský"));
        String king="Vratislav II. získal v roce 1085 jako první český panovník královský titul, i když byl pouze nedědičný.";
        assertEquals("Správná odpověď je Vratislav II.",OnlineRound.shortFreeExplanation(king,"Vratislav II."));
    }

    @Test public void parallelRoundOverlapsRemainingNineteenAndKeepsEleven() throws Exception {
        JSONObject r=round(30,true);
        Network initial=new Network();
        run(r,initial);run(r,initial);
        JSONArray keep=new JSONArray();
        for(int i=0;i<11;i++) keep.put(r.getJSONArray("ready").getJSONObject(i));
        r.put("ready",keep);
        String snapshot=keep.toString();
        java.util.concurrent.CountDownLatch both=new java.util.concurrent.CountDownLatch(2);
        List<Integer> sizes=Collections.synchronizedList(new ArrayList<>());
        List<String> statuses=Collections.synchronizedList(new ArrayList<>());
        Set<String> calls=Collections.synchronizedSet(new HashSet<>());
        OnlineRound.Network net=new OnlineRound.Network(){
            final ThreadLocal<Network> delegate=ThreadLocal.withInitial(Network::new);
            public boolean hasKey(){return true;}
            public JSONArray sources(JSONArray slots,String seed)throws Exception{
                sizes.add(slots.length());return delegate.get().sources(slots,seed);
            }
            public JSONObject paid(JSONObject call,JSONObject body)throws Exception{
                calls.add(call.getString("call_token"));
                if(new JSONObject(body.getString("input")).has("slots")){
                    both.countDown();
                    assertTrue("Both authoring jobs must start before either can finish",both.await(5,java.util.concurrent.TimeUnit.SECONDS));
                }
                return delegate.get().paid(call,body);
            }
            public JSONObject free(JSONObject job){throw new AssertionError();}
        };
        assertTrue(ParallelRound.eligible(r,true));
        ParallelRound.generate(r,net,()->{},()->{},statuses::add);
        assertEquals(30,OnlineRound.playable(r).length());
        assertEquals(4,calls.size());
        Collections.sort(sizes);assertEquals(Arrays.asList(9,10),sizes);
        JSONArray preserved=new JSONArray();
        for(int i=0;i<11;i++)preserved.put(r.getJSONArray("ready").getJSONObject(i));
        assertEquals(snapshot,preserved.toString());
        assertTrue(statuses.contains("Ověřeno a uloženo: 30/30."));
        assertFalse(ParallelRound.eligible(r,true));
    }
    @Test public void parallelResumeReusesDraftsAndCompletedSibling() throws Exception {
        JSONObject r=round(30,true);
        Map<String,Integer> invocations=new java.util.concurrent.ConcurrentHashMap<>();
        java.util.concurrent.atomic.AtomicBoolean fail=new java.util.concurrent.atomic.AtomicBoolean(true);
        OnlineRound.Network net=new OnlineRound.Network(){
            final ThreadLocal<Network> delegate=ThreadLocal.withInitial(Network::new);
            public boolean hasKey(){return true;}
            public JSONArray sources(JSONArray slots,String seed)throws Exception{return delegate.get().sources(slots,seed);}
            public JSONObject paid(JSONObject call,JSONObject body)throws Exception{
                String id=call.getString("call_token");
                invocations.merge(id,1,Integer::sum);
                if(id.contains("_p10_") && id.endsWith("_review") && fail.getAndSet(false)) throw new SocketTimeoutException();
                return delegate.get().paid(call,body);
            }
            public JSONObject free(JSONObject job){throw new AssertionError();}
        };
        assertThrows(SocketTimeoutException.class,()->ParallelRound.generate(r,net,()->{},()->{},s->{}));
        assertEquals(20,r.getJSONArray("ready").length());
        assertTrue(OnlineRound.playable(r).length()<30);
        JSONObject restored=new JSONObject(r.toString());
        ParallelRound.generate(restored,net,()->{},()->{},s->{});
        assertEquals(30,OnlineRound.playable(restored).length());
        assertEquals(6,invocations.size());
        for(Map.Entry<String,Integer> entry:invocations.entrySet())
            assertEquals(entry.getKey().contains("_p10_") && entry.getKey().endsWith("_review")?2:1,entry.getValue().intValue());
    }

    @Test public void engineStartsDirectAndSuppliesAVerifiedReserveInTwoCalls() throws Exception {
        JSONObject r=round(10,false);
        for(int i=0;i<10;i++)r.getJSONArray("plan").getJSONObject(i)
            .put("requested_topic","Vánoce").put("hard",false);
        assertTrue(OnlineRound.useDirectEngine(r));
        Network n=new Network(){
            @Override public JSONObject paid(JSONObject call,JSONObject body)throws Exception {
                assertTrue(call.getBoolean("interactive"));
                JSONObject input=new JSONObject(body.getString("input"));
                JSONArray out=new JSONArray();
                int count;
                if(input.has("slots")){
                    drafts++;count=input.getJSONArray("slots").length();
                    assertEquals(13,count);
                    for(int i=1;i<=count;i++)out.put(new JSONObject().put("slot",i)
                        .put("question","Co bylo v Česku zvykem číslo "+i+"?").put("options",options())
                        .put("correct",1).put("source",-1).put("evidence",""));
                    return envelope("questions",out);
                }
                reviews++;count=input.getJSONArray("items").length();
                assertEquals(13,count);
                for(int i=1;i<=count;i++)out.put(new JSONObject().put("slot",i)
                        .put("answer",i==3||i==11?0:1).put("why","Vysvětlení ověřené odpovědi."));
                return envelope("reviews",out);
            }
        };
        run(r,n);
        assertEquals(10,OnlineRound.playable(r).length());
        assertEquals("Co bylo v Česku zvykem číslo 12?",OnlineRound.playable(r).getJSONObject(2).getString("question"));
        assertEquals(0,n.freeCalls);assertEquals(1,n.drafts);assertEquals(1,n.reviews);
    }
    @Test public void migrateLegacyFreeWaitWithoutStartingAnotherFreeRequest() throws Exception {
        JSONObject r=round(10,false);
        Network n=new Network();run(r,n);assertEquals(3,OnlineRound.playable(r).length());
        String before=r.getJSONArray("ready").toString();
        r.put("batch_end",8).put("batch",new JSONObject().put("request_id","old-provider-job"));
        assertTrue(OnlineRound.useDirectEngine(r));assertFalse(r.has("batch"));assertFalse(r.has("batch_end"));
        assertEquals(before,r.getJSONArray("ready").toString());assertEquals("openai",r.getString("provider"));
        run(r,n);assertEquals(10,OnlineRound.playable(r).length());assertEquals(1,n.freeCalls);
    }
    @Test public void directMigrationKeepsAnAlreadySubmittedPaidPhase() throws Exception {
        JSONObject r=round(10,true);
        JSONObject batch=new JSONObject().put("author",new JSONObject().put("pending_response",
            new JSONObject().put("id","resp_123456")));
        r.put("batch",batch);
        assertFalse(OnlineRound.useDirectEngine(r));
        assertEquals(batch.toString(),r.getJSONObject("batch").toString());
    }
}
