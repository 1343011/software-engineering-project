package com.example.campuslostfound;

import androidx.annotation.NonNull;

public class ItemHistory {
    public long id;
    public int itemId;
    public long changedAt;
    @NonNull public String action = "";
    public String actor, reason;
    public String oldName, newName, oldPlace, newPlace, oldStatus, newStatus;
}
