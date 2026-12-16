package com.example.campuslostfound;

import androidx.room.Dao;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ItemHistoryDao {
    @Query("SELECT * FROM item_history WHERE itemId = :itemId ORDER BY changedAt DESC, id DESC")
    List<ItemHistory> getForItem(int itemId);
}
