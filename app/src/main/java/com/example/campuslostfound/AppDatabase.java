
package com.example.campuslostfound;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
        entities = {Item.class, Claim.class},
        version = 2,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    private static AppDatabase sInstance;

    // 原有的物品資料操作
    public abstract ItemDao itemDao();

    // 新增的認領申請資料操作
    public abstract ClaimDao claimDao();

    // 資料庫從版本 1 升級到版本 2
    private static final Migration MIGRATION_1_2 =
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

    public static synchronized AppDatabase get(Context context) {

        if (sInstance == null) {

            sInstance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "lostfound.db")
                    .addMigrations(MIGRATION_1_2)
                    .build();
        }

        return sInstance;
    }
}
