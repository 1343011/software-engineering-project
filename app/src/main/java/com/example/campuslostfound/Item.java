package com.example.campuslostfound;

public class Item {
    public int id;
    public String type;        // 遺失 或 拾獲
    public String name;
    public long timeMillis;
    public String place;
    public String photoPath;   // 沒選照片時為 null
    public String category;
    public String custody;
    public String publisherContact;
    public int sourceLostId, closedByFoundId;
    public String status = Status.WAIT;
}
