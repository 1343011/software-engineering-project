package com.example.campuslostfound;

/** 聯絡方式規則，發布與認領共用；須與 server.py 的 contact() 一致。 */
final class ContactRule {
    static final String HINT = "請輸入有效的電話（至少 7 碼）或電子郵件";
    private ContactRule() {}

    static boolean valid(String contact) {
        if (contact.length() > 120) return false;
        if (contact.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) return true;
        return contact.matches("\\+?[0-9 ()-]{7,24}") && contact.replaceAll("[^0-9]", "").length() >= 7;
    }
}
