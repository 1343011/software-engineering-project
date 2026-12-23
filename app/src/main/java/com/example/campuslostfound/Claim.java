
package com.example.campuslostfound;

public class Claim {

    // 認領申請編號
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
    public int lostItemId;
    public boolean waitingOther;
    public String itemName, lostItemName, lostItemPlace;
    public String decisionReason, pickup, pickupContact;
}
