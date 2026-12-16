
package com.example.campuslostfound;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
        entities = {Item.class, Claim.class, ItemHistory.class},
        version = 4,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    private static AppDatabase sInstance;

    // 原有的物品資料操作
    public abstract ItemDao itemDao();

    // 新增的認領申請資料操作
    public abstract ClaimDao claimDao();
    public abstract ItemHistoryDao itemHistoryDao();

    // 資料庫從版本 1 升級到版本 2
    static final Migration MIGRATION_1_2 =
            new Migration(1, 2) {

                @Override
                public void migrate(SupportSQLiteDatabase database) {

                    // 新增認領申請資料表
                    database.execSQL(
                            "CREATE TABLE IF NOT EXISTS `claims` (" +
                                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                    "`itemId` INTEGER NOT NULL, " +
                                    "`contact` TEXT, " +
                                    "`reason` TEXT, " +
                                    "`appearance` TEXT, " +
                                    "`color` TEXT, " +
                                    "`brand` TEXT, " +
                                    "`specialMark` TEXT, " +
                                    "`lostTime` TEXT, " +
                                    "`lostPlace` TEXT, " +
                                    "`createdAt` INTEGER NOT NULL, " +
                                    "FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) " +
                                    "ON UPDATE NO ACTION ON DELETE NO ACTION)"
                    );

                    // 建立物品編號索引
                    database.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_claims_itemId` " +
                                    "ON `claims` (`itemId`)"
                    );
                }
            };

    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS item_history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, itemId INTEGER NOT NULL, changedAt INTEGER NOT NULL, action TEXT NOT NULL, oldName TEXT, newName TEXT, oldPlace TEXT, newPlace TEXT, oldStatus TEXT, newStatus TEXT, FOREIGN KEY(itemId) REFERENCES items(id) ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_item_history_itemId ON item_history(itemId)");
            installHistoryTriggers(database);
        }
    };

    // Trigger 與原始資料寫入屬於同一交易；任何 DAO 的寫入皆留下歷程。
    static void installHistoryTriggers(SupportSQLiteDatabase db) {
        db.execSQL("CREATE TRIGGER IF NOT EXISTS item_history_insert AFTER INSERT ON items BEGIN "
                + "INSERT INTO item_history(itemId, changedAt, action, newName, newPlace, newStatus) "
                + "VALUES(NEW.id, CAST(strftime('%s','now') AS INTEGER)*1000, '建立物品', NEW.name, NEW.place, NEW.status); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS item_history_update AFTER UPDATE OF name, place, status ON items "
                + "WHEN OLD.name IS NOT NEW.name OR OLD.place IS NOT NEW.place OR OLD.status IS NOT NEW.status BEGIN "
                + "INSERT INTO item_history(itemId, changedAt, action, oldName, newName, oldPlace, newPlace, oldStatus, newStatus) "
                + "VALUES(NEW.id, CAST(strftime('%s','now') AS INTEGER)*1000, '更新物品', OLD.name, NEW.name, OLD.place, NEW.place, OLD.status, NEW.status); END");
    }

    static final Callback HISTORY_CALLBACK = new Callback() {
        @Override public void onCreate(SupportSQLiteDatabase db) {
            installHistoryTriggers(db);
        }
        @Override public void onOpen(SupportSQLiteDatabase db) {
            installHistoryTriggers(db);
        }
    };

    static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE items ADD COLUMN category TEXT");
            database.execSQL("ALTER TABLE items ADD COLUMN custody TEXT");
            database.execSQL("ALTER TABLE claims ADD COLUMN reviewState TEXT");
            database.execSQL("UPDATE claims SET reviewState = '已結案' WHERE itemId IN (SELECT id FROM items WHERE status = '已領回')");
            database.execSQL("UPDATE items SET status = '審核中' WHERE type = '拾獲' AND status = '待認領' AND EXISTS (SELECT 1 FROM claims WHERE claims.itemId = items.id AND claims.reviewState IS NULL)");
        }
    };

    public static synchronized AppDatabase get(Context context) {

        if (sInstance == null) {

            sInstance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "lostfound.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .addCallback(HISTORY_CALLBACK)
                    .build();
        }

        return sInstance;
    }
}
