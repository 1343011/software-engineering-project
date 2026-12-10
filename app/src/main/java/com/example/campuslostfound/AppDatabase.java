package com.example.campuslostfound;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(entities = {Item.class}, version = 1, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {
    private static AppDatabase sInstance;

    public abstract ItemDao itemDao();

    public static synchronized AppDatabase get(Context context) {
        if (sInstance == null) {
            sInstance = Room.databaseBuilder(
                    context.getApplicationContext(), AppDatabase.class, "lostfound.db").build();
        }
        return sInstance;
    }
}