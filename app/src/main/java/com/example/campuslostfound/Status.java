package com.example.campuslostfound;

/** 刊登類型與狀態的唯一定義，須與 server/shared.py 一致（server/test_api.py 會核對）。 */
final class Status {
    // 刊登類型
    static final String LOST = "遺失", FOUND = "拾獲";
    // 物品狀態
    static final String WAIT = "待認領", REVIEW = "審核中", READY = "待領取", DONE = "已領回", WITHDRAWN = "已撤回";
    // 認領申請狀態
    static final String REQUEST = "待審核", APPROVED = "核對通過", REJECTED = "未通過", CLOSED = "已領取", CANCELLED = "已結案";
    private Status() {}

    /** 遺失公告對使用者顯示「尋找中／已找回」。 */
    static String display(Item i) {
        if (WITHDRAWN.equals(i.status)) return WITHDRAWN;
        if (LOST.equals(i.type)) return DONE.equals(i.status) ? "已找回" : "尋找中";
        return i.status == null ? WAIT : i.status;
    }
    static String ofClaim(Claim c) { return c.reviewState == null ? REQUEST : c.reviewState; }
    /** 是否接受認領；伺服器仍會再次檢查。 */
    static boolean accepting(Item i) {
        return i != null && FOUND.equals(i.type) && (WAIT.equals(i.status) || REVIEW.equals(i.status));
    }
}
