package com.example.campuslostfound;

import android.content.Context;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ItemHistoryTest {
    @Test public void recordsChangesWithoutDuplicateNoOpOrStaleWrite() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppDatabase db = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .addCallback(AppDatabase.HISTORY_CALLBACK).allowMainThreadQueries().build();
        try {
            Item item = new Item();
            item.name = "測試雨傘";
            item.place = "圖書館";
            item.type = "拾獲";
            item.timeMillis = 123L;
            int id = (int) db.itemDao().insert(item);
            assertEquals(1, db.itemHistoryDao().getForItem(id).size());
            assertEquals(1, db.itemDao().updateManagedItemChecked(id, "黑色雨傘", "系辦", "待認領",
                    "測試雨傘", "圖書館", "待認領"));
            assertEquals(0, db.itemDao().updateManagedItemChecked(id, "錯誤覆寫", "圖書館", "待認領",
                    "測試雨傘", "圖書館", "待認領"));
            db.itemDao().updateItemInfo(id, "黑色雨傘", "系辦");
            assertEquals(2, db.itemHistoryDao().getForItem(id).size());
            Claim claim = new Claim();
            claim.itemId = id;
            claim.createdAt = 123L;
            db.claimDao().insert(claim);
            assertEquals(1, db.claimDao().getByItemId(id).size());
            assertEquals(1, db.itemDao().updateStatusChecked(id, "審核中", "待認領"));
            assertEquals(1, db.itemDao().updateStatusChecked(id, "已領回", "審核中"));
            List<ItemHistory> history = db.itemHistoryDao().getForItem(id);
            assertEquals(4, history.size());
            assertEquals("審核中", history.get(0).oldStatus);
            assertEquals("已領回", history.get(0).newStatus);
            assertEquals("已領回", db.itemDao().getById(id).status);
            db.beginTransaction();
            try {
                db.itemDao().updateStatus(id, "待認領");
            } finally {
                db.endTransaction();
            }
            assertEquals(4, db.itemHistoryDao().getForItem(id).size());
            assertEquals("已領回", db.itemDao().getById(id).status);
        } finally { db.close(); }
    }
}
