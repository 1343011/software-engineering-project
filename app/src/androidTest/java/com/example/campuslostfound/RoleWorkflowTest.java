package com.example.campuslostfound;

import android.content.Context;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RoleWorkflowTest {
    @Test public void submitReviewRejectApproveHandoverAndReopen() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase db=Room.inMemoryDatabaseBuilder(context,AppDatabase.class)
                .addCallback(AppDatabase.HISTORY_CALLBACK).allowMainThreadQueries().build();
        try {
            Item item=new Item();item.name="測試雨傘";item.type="拾獲";item.place="圖書館";
            item.category="雨具";item.custody="已交至招領處 · 系辦";
            int id=(int)db.itemDao().insert(item);
            Claim a=new Claim();a.itemId=id;a.contact="a@example.test";Workflow.submit(db,a);
            Claim b=new Claim();b.itemId=id;b.contact="b@example.test";Workflow.submit(db,b);
            Claim duplicate=new Claim();duplicate.itemId=id;duplicate.contact="A@example.test";
            try {Workflow.submit(db,duplicate);fail("duplicate allowed");}catch(IllegalStateException expected){}
            assertEquals(2,db.claimDao().getByItemId(id).size());
            assertEquals(Workflow.REVIEW,db.itemDao().getById(id).status);
            int aId=0,bId=0;
            for(Claim c:db.claimDao().getByItemId(id)){if(c.contact.startsWith("a"))aId=c.id;else bId=c.id;}
            Workflow.decide(db,aId,false);
            assertEquals(Workflow.REVIEW,db.itemDao().getById(id).status);
            assertEquals(Workflow.REJECTED,db.claimDao().getById(aId).reviewState);
            Workflow.decide(db,bId,true);
            assertEquals(Workflow.READY,db.itemDao().getById(id).status);
            Workflow.returnItem(db,id,Workflow.READY);
            assertEquals(Workflow.DONE,db.itemDao().getById(id).status);
            assertEquals(Workflow.CLOSED,db.claimDao().getById(bId).reviewState);
            assertEquals(4,db.itemHistoryDao().getForItem(id).size());
            Workflow.reopen(db,id);
            assertEquals(Workflow.WAIT,db.itemDao().getById(id).status);
            assertEquals(Workflow.CANCELLED,db.claimDao().getById(bId).reviewState);
        } finally {db.close();}
    }
}
