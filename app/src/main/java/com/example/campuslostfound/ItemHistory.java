package com.example.campuslostfound;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "item_history",
        foreignKeys = @ForeignKey(entity = Item.class, parentColumns = "id",
                childColumns = "itemId", onDelete = ForeignKey.CASCADE),
        indices = @Index("itemId"))
public class ItemHistory {
    @PrimaryKey(autoGenerate = true) public long id;
    public int itemId;
    public long changedAt;
    @NonNull public String action = "";
    @androidx.room.Ignore public String actor, reason;
    public String oldName, newName, oldPlace, newPlace, oldStatus, newStatus;
}
