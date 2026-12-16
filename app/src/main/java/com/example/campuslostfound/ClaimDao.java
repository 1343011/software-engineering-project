
package com.example.campuslostfound;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ClaimDao {

    // 新增認領申請
    @Insert
    long insert(Claim claim);

    // 取得所有認領申請
    @Query("SELECT * FROM claims ORDER BY createdAt DESC")
    List<Claim> getAll();

    // 依照物品編號取得認領申請
    @Query("SELECT * FROM claims WHERE itemId = :itemId ORDER BY createdAt DESC")
    List<Claim> getByItemId(int itemId);

    // 依照認領申請編號取得詳細資料
    @Query("SELECT * FROM claims WHERE id = :claimId LIMIT 1")
    Claim getById(int claimId);

    @Query("SELECT COUNT(*) FROM claims WHERE itemId = :itemId AND (reviewState IS NULL OR reviewState = '待審核')")
    int pendingCount(int itemId);

    @Query("UPDATE claims SET reviewState = :state WHERE id = :id")
    int setState(int id, String state);

    @Query("UPDATE claims SET reviewState = :state WHERE itemId = :itemId AND (reviewState IS NULL OR reviewState = '待審核')")
    int resolvePending(int itemId, String state);

    @Query("UPDATE claims SET reviewState = :state WHERE itemId = :itemId AND reviewState = :oldState")
    int updateStateForItem(int itemId, String oldState, String state);
}
