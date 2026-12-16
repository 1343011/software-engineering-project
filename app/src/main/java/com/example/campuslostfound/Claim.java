
package com.example.campuslostfound;

import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "claims",
        foreignKeys = @ForeignKey(
                entity = Item.class,
                parentColumns = "id",
                childColumns = "itemId"
        ),
        indices = {
                @Index("itemId")
        }
)
public class Claim {

    // 認領申請編號
    @PrimaryKey(autoGenerate = true)
    public int id;

    // 對應原本的物品編號
    public int itemId;

    // 申請人資訊
    public String contact;
    public String reason;

    // 物品特徵
    public String appearance;
    public String color;
    public String brand;
    public String specialMark;

    // 遺失資訊
    public String lostTime;
    public String lostPlace;

    // 申請建立時間
    public long createdAt;
    public String reviewState;
    @androidx.room.Ignore public int lostItemId;
    @androidx.room.Ignore public boolean waitingOther;
    @androidx.room.Ignore public String itemName, lostItemName, lostItemPlace;
    @androidx.room.Ignore public String decisionReason, pickup, pickupContact;
}
