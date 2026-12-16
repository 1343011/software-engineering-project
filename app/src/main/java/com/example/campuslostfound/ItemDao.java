
package com.example.campuslostfound;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ItemDao {

    @Insert
    long insert(Item item);

    @Query("SELECT * FROM items ORDER BY timeMillis DESC")
    List<Item> getAll();

    // 查詢單筆物品資料
    @Query("SELECT * FROM items WHERE id = :id")
    Item getById(int id);

    // 修改物品名稱及地點
    @Query("UPDATE items SET name = :name, place = :place WHERE id = :id")
    int updateItemInfo(int id, String name, String place);

    // 更新物品認領狀態
    @Query("UPDATE items SET status = :status WHERE id = :id")
    int updateStatus(int id, String status);

    // 同時更新物品資訊及認領狀態
    @Query("UPDATE items SET name = :name, place = :place, status = :status WHERE id = :id")
    int updateManagedItem(int id, String name, String place, String status);

    @Query("UPDATE items SET name = :name, place = :place, status = :status WHERE id = :id AND name IS :oldName AND place IS :oldPlace AND status IS :oldStatus")
    int updateManagedItemChecked(int id, String name, String place, String status,
                                 String oldName, String oldPlace, String oldStatus);

    @Query("UPDATE items SET status = :status WHERE id = :id AND status IS :oldStatus")
    int updateStatusChecked(int id, String status, String oldStatus);
}
