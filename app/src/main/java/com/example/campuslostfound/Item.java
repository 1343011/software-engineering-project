package com.example.campuslostfound;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "items")
public class Item {
    @PrimaryKey(autoGenerate = true)
    public int id;
    public String type;        // 遺失 或 拾獲
    public String name;
    public long timeMillis;
    public String place;
    public String photoPath;   // 沒選照片時為 null
    public String category;
    public String custody;
    @androidx.room.Ignore public String publisherContact;
    @androidx.room.Ignore public int sourceLostId, closedByFoundId;
    public String status = "待認領";
}