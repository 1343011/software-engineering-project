package com.example.campuslostfound;

import java.util.Objects;

// 所有認領流程於一筆 Room 交易完成，避免品項狀態與申請狀態不一致。
public final class Workflow {
    public static final String WAIT = "待認領", REVIEW = "審核中", READY = "待領取", DONE = "已領回";
    public static final String REQUEST = "待審核", APPROVED = "核對通過", REJECTED = "未通過", CLOSED = "已領取", CANCELLED = "已結案";
    private Workflow() {}
    public static String displayStatus(Item i){
        if("已撤回".equals(i.status))return "已撤回";
        if("遺失".equals(i.type))return DONE.equals(i.status)?"已找回":"尋找中";
        return i.status==null?WAIT:i.status;
    }
    public static String claimState(Claim c) { return c.reviewState == null ? REQUEST : c.reviewState; }
    public static boolean accepting(Item i) {
        return i != null && "拾獲".equals(i.type) && (WAIT.equals(i.status) || REVIEW.equals(i.status));
    }
    private static String normalizedContact(String c) {
        String value=c==null?"":c.trim().toLowerCase(java.util.Locale.ROOT);
        return value.contains("@")?value:value.replaceAll("[\\s()-]","");
    }
    public static void submit(AppDatabase db, Claim c) {
        db.runInTransaction(() -> {
            Item item = db.itemDao().getById(c.itemId);
            if (!accepting(item)) throw new IllegalStateException("這件物品目前不接受認領");
            for (Claim existing : db.claimDao().getByItemId(c.itemId)) {
                if (REQUEST.equals(claimState(existing)) && normalizedContact(existing.contact).equals(normalizedContact(c.contact)))
                    throw new IllegalStateException("此聯絡方式已提出申請，請查看本機認領紀錄");
            }
            c.reviewState = REQUEST;
            db.claimDao().insert(c);
            db.itemDao().updateStatus(item.id, REVIEW);
        });
    }
    public static void decide(AppDatabase db, int claimId, boolean approve) {
        db.runInTransaction(() -> {
            Claim c = db.claimDao().getById(claimId);
            if (c == null || !REQUEST.equals(claimState(c))) throw new IllegalStateException("申請已處理");
            Item i = db.itemDao().getById(c.itemId);
            if (!accepting(i)) throw new IllegalStateException("物品狀態已變更");
            db.claimDao().setState(c.id, approve ? APPROVED : REJECTED);
            if (approve) {
                // 一次只安排一位領取；其他申請仍保留待處理，直到交還結案。
                db.itemDao().updateStatus(i.id, READY);
            } else {
                db.itemDao().updateStatus(i.id, db.claimDao().pendingCount(i.id) > 0 ? REVIEW : WAIT);
            }
        });
    }
    public static void returnItem(AppDatabase db, int id, String expected) {
        db.runInTransaction(() -> {
            Item i = db.itemDao().getById(id);
            if (i == null || !Objects.equals(i.status, expected) || DONE.equals(i.status))
                throw new IllegalStateException("物品狀態已變更");
            if (REVIEW.equals(i.status) || (WAIT.equals(i.status) && db.claimDao().pendingCount(id)>0))
                throw new IllegalStateException("請先完成認領審核");
            db.claimDao().updateStateForItem(id, APPROVED, CLOSED);
            db.claimDao().resolvePending(id, CANCELLED);
            db.itemDao().updateStatus(id, DONE);
        });
    }
    public static void reopen(AppDatabase db, int id) {
        db.runInTransaction(() -> {
            Item i = db.itemDao().getById(id);
            if (i == null || !(DONE.equals(i.status) || READY.equals(i.status)))
                throw new IllegalStateException("狀態已變更");
            db.claimDao().updateStateForItem(id, APPROVED, CANCELLED);
            db.claimDao().updateStateForItem(id, CLOSED, CANCELLED);
            db.itemDao().updateStatus(id, db.claimDao().pendingCount(id)>0 ? REVIEW : WAIT);
        });
    }
}
